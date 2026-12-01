use std::{future::Future, io, net::SocketAddr, sync::Arc, time::Duration};

use async_trait::async_trait;
use jni::{
    JNIEnv,
    objects::{JObject, JString, JValue},
    sys::jstring,
};
use ngrok::{
    Error, Session,
    config::{Binding, ForwarderBuilder, Scheme},
    session::{ConnectError, Connector, IoStream},
    tunnel::{AcceptError, EndpointInfo, TunnelCloser},
};
use tokio::{
    net::{TcpStream, lookup_host},
    task::JoinSet,
    time::{interval, sleep, timeout},
};
use tokio_rustls::{
    TlsConnector, client::TlsStream, rustls::{ClientConfig, pki_types::ServerName},
};
use url::Url;

const STARTUP: Duration = Duration::from_secs(60);
const CLOSE: Duration = Duration::from_secs(5);

struct AgentConnector;

#[async_trait]
impl Connector for AgentConnector {
    async fn connect(
        &self,
        host: String,
        port: u16,
        config: Arc<ClientConfig>,
        _: Option<AcceptError>,
    ) -> Result<Box<dyn IoStream>, ConnectError> {
        let addresses: Vec<_> = timeout(STARTUP, lookup_host((host.as_str(), port)))
            .await
            .map_err(|_| ConnectError::Tcp(timed_out("Grox DNS lookup timed out.")))?
            .map_err(ConnectError::Tcp)?
            .collect();
        let Some(first) = addresses.first() else {
            return Err(ConnectError::Tcp(io::Error::new(
                io::ErrorKind::NotFound, "No Grox agent addresses resolved.",
            )));
        };
        let prefer_ipv4 = first.is_ipv4();
        let (preferred, alternate): (Vec<_>, Vec<_>) = addresses.into_iter()
            .partition(|addr| addr.is_ipv4() == prefer_ipv4);
        let name = ServerName::try_from(host)
            .map_err(|error| ConnectError::Tls(io::Error::new(io::ErrorKind::InvalidInput, error)))?;
        let connector = TlsConnector::from(config);
        let mut attempts = JoinSet::new();
        for (offset, family) in [(0, preferred), (250, alternate)] {
            for (index, address) in family.into_iter().take(8).enumerate() {
                let connector = connector.clone();
                let name = name.clone();
                attempts.spawn(async move {
                    sleep(Duration::from_millis(offset + 500 * index as u64)).await;
                    connect_address(address, connector, name).await
                });
            }
        }

        let mut last = ConnectError::Tcp(timed_out("No Grox agent address connected."));
        while let Some(result) = attempts.join_next().await {
            match result {
                Ok(Ok(stream)) => return Ok(Box::new(stream)),
                Ok(Err(error)) => {
                    if !matches!(last, ConnectError::Tls(_)) {
                        last = error;
                    }
                }
                Err(_) => {}
            }
        }
        Err(last)
    }
}

fn timed_out(message: &'static str) -> io::Error {
    io::Error::new(io::ErrorKind::TimedOut, message)
}

async fn connect_address(
    address: SocketAddr,
    connector: TlsConnector,
    name: ServerName<'static>,
) -> Result<TlsStream<TcpStream>, ConnectError> {
    let stream = timeout(Duration::from_secs(4), TcpStream::connect(address))
        .await
        .map_err(|_| ConnectError::Tcp(timed_out("Grox TCP connection timed out.")))?
        .map_err(ConnectError::Tcp)?;
    timeout(Duration::from_secs(12), connector.connect(name, stream))
        .await
        .map_err(|_| ConnectError::Tls(timed_out("Grox TLS handshake timed out.")))?
        .map_err(ConnectError::Tls)
}

async fn until_stop<T>(
    task: impl Future<Output = T>,
    event: &mut impl FnMut(&str, &str) -> bool,
) -> Option<T> {
    tokio::pin!(task);
    let mut poll = interval(Duration::from_millis(100));
    loop {
        tokio::select! {
            biased;
            _ = poll.tick() => {
                if event("poll", "") {
                    return None;
                }
            }
            result = &mut task => return Some(result),
        }
    }
}

fn ngrok_error(message: &str, error: &impl Error) -> String {
    let code = error.error_code().filter(|code| {
        code.strip_prefix("ERR_NGROK_")
            .is_some_and(|suffix| !suffix.is_empty() && suffix.bytes().all(|byte| byte.is_ascii_digit()))
    });
    match code {
        Some(code) => format!("{message} ({code})"),
        None => message.to_owned(),
    }
}

async fn run(
    origin: String,
    token: String,
    port: i32,
    event: &mut impl FnMut(&str, &str) -> bool,
) -> Result<(), String> {
    let url = Url::parse(&origin).map_err(|_| "Invalid Grox URL.")?;
    let host = url.host_str().ok_or("Invalid Grox hostname.")?;
    let upstream = Url::parse(&format!("http://127.0.0.1:{port}"))
        .map_err(|_| "Invalid Grox listener port.")?;
    let mut builder = Session::builder();
    builder.authtoken(token).connector(AgentConnector);
    event("progress", "Connecting to Grox...");
    let mut session = match until_stop(timeout(STARTUP, builder.connect()), event).await {
        None => return Ok(()),
        Some(Err(_)) => return Err("Grox connection timed out.".into()),
        Some(Ok(Err(error))) => {
            let message = match &error {
                ConnectError::Tcp(_) => "Could not reach Grox.",
                ConnectError::Tls(_) => "Grox TLS handshake failed.",
                ConnectError::Auth(_) => "Grox authentication failed.",
                _ => "Could not start the Grox session.",
            };
            return Err(ngrok_error(message, &error));
        }
        Some(Ok(Ok(session))) => session,
    };

    let result = async {
        let mut endpoint = session.http_endpoint();
        endpoint.scheme(Scheme::HTTPS).binding(Binding::Public)
            .domain(host).pooling_enabled(false);
        event("progress", "Registering Grox endpoint...");
        let mut forwarder = match until_stop(
            timeout(STARTUP, endpoint.listen_and_forward(upstream)), event,
        ).await {
            None => return Ok(()),
            Some(Err(_)) => return Err("Grox endpoint registration timed out.".into()),
            Some(Ok(Err(error))) => return Err(ngrok_error("Could not register Grox endpoint.", &error)),
            Some(Ok(Ok(forwarder))) => forwarder,
        };
        let assigned = forwarder.url().trim_end_matches('/').to_owned();
        let outcome = if assigned != origin {
            Err("Grox returned an unexpected URL.".into())
        } else if !event("ready", &assigned) && until_stop(forwarder.join(), event).await.is_some() {
            Err("Grox forwarding closed.".into())
        } else {
            Ok(())
        };
        let closed = matches!(timeout(CLOSE, forwarder.close()).await, Ok(Ok(())));
        outcome.and(if closed { Ok(()) } else { Err("Grox endpoint closure was not confirmed.".into()) })
    }.await;
    let closed = matches!(timeout(CLOSE, session.close()).await, Ok(Ok(())));
    result.and(if closed { Ok(()) } else { Err("Grox session closure was not confirmed.".into()) })
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_chad_tfdroid_GroxTunnel_runNative(
    mut env: JNIEnv, tunnel: JObject, origin: JString, token: JString, port: i32,
) -> jstring {
    let result = (|| {
        let origin = env.get_string(&origin).map(String::from).map_err(|_| "Invalid Grox URL.")?;
        let token = env.get_string(&token).map(String::from).map_err(|_| "Invalid Grox authtoken.")?;
        let runtime = tokio::runtime::Builder::new_current_thread().enable_all().build()
            .map_err(|_| "Could not start the Grox worker.")?;

        let poll = env.new_string("poll").map_err(|_| "Could not initialize Grox.")?;
        let empty = env.new_string("").map_err(|_| "Could not initialize Grox.")?;
        let mut event = |stage: &str, detail: &str| {
            if stage == "poll" {
                return env.call_method(
                    &tunnel, "event", "(Ljava/lang/String;Ljava/lang/String;)Z",
                    &[JValue::Object(&poll), JValue::Object(&empty)],
                ).and_then(|value| value.z()).unwrap_or(true);
            }
            env.with_local_frame(2, |env| {
                let stage = env.new_string(stage)?;
                let detail = env.new_string(detail)?;
                env.call_method(
                    &tunnel, "event", "(Ljava/lang/String;Ljava/lang/String;)Z",
                    &[JValue::Object(&stage), JValue::Object(&detail)],
                )?.z()
            }).unwrap_or(true)
        };
        let result = runtime.block_on(run(origin, token, port, &mut event));
        // Android DNS lookup can outlive its canceled future.
        runtime.shutdown_timeout(Duration::from_millis(500));
        result
    })();
    match result {
        Ok(()) => std::ptr::null_mut(),
        Err(message) => env.new_string(message).map(|value| value.into_raw()).unwrap_or(std::ptr::null_mut()),
    }
}
