package org.endeavourhealth.im.api;

import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;

import java.io.File;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;

/**
 * One embedded Tomcat 11 per test JVM, deploying src/main/webapp with its real web.xml and META-INF/context.xml
 * (the Casdoor valve there is the test stand-in from src/test/java). Webapp classes load from the test classpath,
 * so tests share static state with the webapp (e.g. the DAL's ConnectionPool).
 */
public final class EmbeddedServer {

    public static final String CONTEXT = "/vhp-information-model";

    private static Tomcat tomcat;
    private static String base;
    private static final HttpClient http = HttpClient.newHttpClient();

    private EmbeddedServer() {
    }

    public static synchronized String base() throws Exception {
        if (base == null) {
            File dir = Files.createTempDirectory("im-tomcat").toFile();
            tomcat = new Tomcat();
            tomcat.setBaseDir(dir.getAbsolutePath());
            tomcat.setPort(0);
            tomcat.getConnector();
            Context ctx = tomcat.addWebapp(CONTEXT, new File("src/main/webapp").getAbsolutePath());
            ctx.setParentClassLoader(EmbeddedServer.class.getClassLoader());
            tomcat.start();
            if (!"STARTED".equals(ctx.getStateName()))
                throw new IllegalStateException("webapp failed to start - see log");

            base = "http://127.0.0.1:" + tomcat.getConnector().getLocalPort() + CONTEXT;
            Runtime.getRuntime().addShutdownHook(new Thread(EmbeddedServer::stop));
        }
        return base;
    }

    private static synchronized void stop() {
        try {
            if (tomcat != null) {
                tomcat.stop();
                tomcat.destroy();
            }
        } catch (Exception ignored) {
        }
    }

    public static HttpRequest.Builder request(String path, String user, String roles) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base() + path)).timeout(Duration.ofSeconds(60));
        if (user != null)
            b.header("X-Test-User", user);
        if (roles != null)
            b.header("X-Test-Roles", roles);
        return b;
    }

    public static HttpResponse<String> send(HttpRequest r) throws Exception {
        return http.send(r, HttpResponse.BodyHandlers.ofString());
    }

    public static HttpResponse<byte[]> sendForBytes(HttpRequest r) throws Exception {
        return http.send(r, HttpResponse.BodyHandlers.ofByteArray());
    }
}
