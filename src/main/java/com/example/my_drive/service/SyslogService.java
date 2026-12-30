package com.example.my_drive.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import jakarta.annotation.PreDestroy;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.*;

/** Forwards the application log to a syslog server (RFC 5424). Logging never waits for the network. */
@Service
public class SyslogService {

    public record Config(boolean enabled, String host, int port, String protocol, int facility,
                         String severity, String appName) { }

    public static final List<String> PROTOCOLS = List.of("UDP", "TCP", "TLS");
    public static final List<String> SEVERITIES = List.of("INFO", "WARN", "ERROR");

    private final Path file;
    private volatile Config config;
    /** Full queue = newest messages are dropped, so a dead server cannot fill the memory. */
    private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(1000), new ThreadPoolExecutor.DiscardPolicy());

    public SyslogService(@Value("${app.syslog.file:syslog.properties}") String path) {
        this.file = Path.of(path);
        this.config = load();
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                forward(event);
            }
        };
        appender.setName("SYSLOG");
        appender.setContext(root.getLoggerContext());
        appender.start();
        root.detachAppender("SYSLOG");                 // a restart must not add a second one
        root.addAppender(appender);
    }

    public Config config() {
        return config;
    }

    private void forward(ILoggingEvent event) {
        Config c = config;
        if (!c.enabled() || !event.getLevel().isGreaterOrEqual(Level.toLevel(c.severity()))) return;
        int severity = event.getLevel() == Level.ERROR ? 3 : event.getLevel() == Level.WARN ? 4 : 6;
        String text = event.getLoggerName() + ": " + event.getFormattedMessage()
                + (event.getThrowableProxy() == null ? "" : " (" + event.getThrowableProxy().getClassName() + ")");
        byte[] message = message(c, severity, text);
        sender.execute(() -> {
            try {
                send(c, message);
            } catch (IOException e) {
                System.err.println("Syslog message not sent: " + e.getMessage());   // logging here would loop
            }
        });
    }

    /** Sends one message with these values, without saving them. */
    public void test(Config c) throws IOException {
        check(c);
        send(c, message(c, 6, "Test message from " + c.appName()));
    }

    public synchronized void save(Config c) throws IOException {
        check(c);
        Properties p = new Properties();
        p.setProperty("enabled", String.valueOf(c.enabled()));
        p.setProperty("host", c.host());
        p.setProperty("port", String.valueOf(c.port()));
        p.setProperty("protocol", c.protocol());
        p.setProperty("facility", String.valueOf(c.facility()));
        p.setProperty("severity", c.severity());
        p.setProperty("appName", c.appName());
        try (Writer out = Files.newBufferedWriter(file)) {
            p.store(out, "Syslog forwarding");
        }
        config = c;
    }

    private Config load() {
        Properties p = new Properties();
        if (Files.exists(file)) {
            try (Reader in = Files.newBufferedReader(file)) {
                p.load(in);
            } catch (IOException e) {
                System.err.println("Syslog settings could not be read: " + e.getMessage());
            }
        }
        return new Config(Boolean.parseBoolean(p.getProperty("enabled")), p.getProperty("host", ""),
                Integer.parseInt(p.getProperty("port", "514")), p.getProperty("protocol", "UDP"),
                Integer.parseInt(p.getProperty("facility", "16")), p.getProperty("severity", "INFO"),
                p.getProperty("appName", "securexfer"));
    }

    private static void check(Config c) {
        if (!c.host().matches("[A-Za-z0-9._:-]{1,253}"))
            throw new IllegalArgumentException("Enter a server IP address or host name.");
        if (c.port() < 1 || c.port() > 65535) throw new IllegalArgumentException("Port must be 1 to 65535.");
        if (!PROTOCOLS.contains(c.protocol()) || !SEVERITIES.contains(c.severity()) || c.facility() < 0 || c.facility() > 23)
            throw new IllegalArgumentException("Choose a listed protocol, facility and severity.");
        if (!c.appName().matches("[A-Za-z0-9._-]{1,48}"))
            throw new IllegalArgumentException("App name: up to 48 letters, digits, dots, dashes or underscores.");
    }

    private static byte[] message(Config c, int severity, String text) {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            host = "-";
        }
        String clean = text.replaceAll("\\p{Cntrl}+", " ");     // no forged extra lines
        if (clean.length() > 1500) clean = clean.substring(0, 1500);
        return ("<" + (c.facility() * 8 + severity) + ">1 " + Instant.now().truncatedTo(ChronoUnit.MILLIS) + " "
                + host + " " + c.appName() + " " + ProcessHandle.current().pid() + " - - " + clean)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static void send(Config c, byte[] message) throws IOException {
        if (c.protocol().equals("UDP")) {
            try (DatagramSocket socket = new DatagramSocket()) {
                socket.send(new DatagramPacket(message, message.length, InetAddress.getByName(c.host()), c.port()));
            }
            return;
        }
        try (Socket plain = new Socket()) {
            plain.connect(new InetSocketAddress(c.host(), c.port()), 5000);
            plain.setSoTimeout(5000);
            Socket socket = plain;
            if (c.protocol().equals("TLS")) {
                SSLSocket tls = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(plain, c.host(), c.port(), true);
                SSLParameters parameters = tls.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");      // the certificate must match the name
                tls.setSSLParameters(parameters);
                tls.startHandshake();
                socket = tls;
            }
            OutputStream out = socket.getOutputStream();
            out.write((message.length + " ").getBytes(StandardCharsets.US_ASCII));   // RFC 6587 framing
            out.write(message);
            out.flush();
        }
    }

    @PreDestroy
    void shutdown() {
        sender.shutdown();
    }
}