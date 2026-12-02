package org.endeavourhealth.im.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A JDK HttpServer that records each request and answers from a queue of canned replies (default 200 + ""). */
public final class StubServer implements AutoCloseable {

    public record Recorded(String method, String rawPath, String rawQuery, Map<String, List<String>> headers, String body) {
        public String header(String name) {
            for (Map.Entry<String, List<String>> e : headers.entrySet())
                if (e.getKey() != null && e.getKey().equalsIgnoreCase(name))
                    return e.getValue().get(0);
            return null;
        }
    }

    public record Canned(int status, String contentType, String body) {
    }

    private final HttpServer server;
    private final List<Recorded> requests = new ArrayList<>();
    private final Map<String, Deque<Canned>> replies = new ConcurrentHashMap<>();

    public StubServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    public String url(String contextPath) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + contextPath;
    }

    /** Queue a reply for a path (exact match of the request path). */
    public StubServer reply(String path, int status, String contentType, String body) {
        replies.computeIfAbsent(path, p -> new ArrayDeque<>()).add(new Canned(status, contentType, body));
        return this;
    }

    public synchronized List<Recorded> requests() {
        return new ArrayList<>(requests);
    }

    public synchronized Recorded last() {
        return requests.get(requests.size() - 1);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        synchronized (this) {
            requests.add(new Recorded(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestURI().getRawQuery(), Map.copyOf(exchange.getRequestHeaders()), body));
        }
        Deque<Canned> queue = replies.get(exchange.getRequestURI().getPath());
        Canned canned = queue == null || queue.isEmpty() ? new Canned(200, "text/plain", "") : queue.poll();
        byte[] bytes = canned.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", canned.contentType());
        exchange.sendResponseHeaders(canned.status(), bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0)
            exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
