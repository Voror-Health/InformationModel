package org.endeavourhealth.im.imv2receiver;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.AnonymousAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder;
import com.amazonaws.services.s3.AmazonS3;
import com.amazonaws.services.s3.AmazonS3ClientBuilder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Minimal in-memory S3 (path-style) for the tests: just the calls SetImporter makes - ListObjects (v1),
 * GetObject, DeleteObject - plus PutObject so tests can seed it with the real client. Replaces the original
 * test's io.findify:s3mock (Akka based, abandoned, and not needed for four calls).
 */
class S3Stub implements AutoCloseable {
    private final HttpServer server;
    /** bucket -> (key -> content) */
    final Map<String, Map<String, byte[]>> buckets = new ConcurrentHashMap<>();
    final List<String> requests = new ArrayList<>();

    S3Stub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String endpoint() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /** An AmazonS3 client for this stub, built as in the original test (path-style, anonymous). */
    AmazonS3 client() {
        return AmazonS3ClientBuilder
            .standard()
            .withPathStyleAccessEnabled(true)
            .withEndpointConfiguration(new AwsClientBuilder.EndpointConfiguration(endpoint(), "eu-west-2"))
            .withCredentials(new AWSStaticCredentialsProvider(new AnonymousAWSCredentials()))
            .build();
    }

    void put(String bucket, String key, String content) {
        buckets.computeIfAbsent(bucket, b -> new TreeMap<>()).put(key, content.getBytes(StandardCharsets.UTF_8));
    }

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();   // decoded
            String method = ex.getRequestMethod();
            synchronized (requests) {
                requests.add(method + " " + path);
            }
            String[] parts = path.substring(1).split("/", 2);
            String bucket = parts[0];
            String key = parts.length > 1 ? parts[1] : "";

            if (key.isEmpty() && "PUT".equals(method)) {
                buckets.computeIfAbsent(bucket, b -> new TreeMap<>());
                send(ex, 200, "application/xml", new byte[0]);
                return;
            }

            Map<String, byte[]> objects = buckets.get(bucket);
            if (objects == null) {
                send(ex, 404, "application/xml", error("NoSuchBucket", bucket));
                return;
            }

            if (key.isEmpty() && "GET".equals(method)) {
                send(ex, 200, "application/xml", listing(bucket, objects));
            } else if ("PUT".equals(method)) {
                byte[] body = ex.getRequestBody().readAllBytes();
                objects.put(key, body);
                ex.getResponseHeaders().add("ETag", etag(body));
                send(ex, 200, "application/xml", new byte[0]);
            } else if ("GET".equals(method)) {
                byte[] body = objects.get(key);
                if (body == null)
                    send(ex, 404, "application/xml", error("NoSuchKey", key));
                else {
                    ex.getResponseHeaders().add("ETag", etag(body));
                    send(ex, 200, "application/octet-stream", body);
                }
            } else if ("DELETE".equals(method)) {
                objects.remove(key);
                ex.sendResponseHeaders(204, -1);
            } else {
                send(ex, 405, "application/xml", error("MethodNotAllowed", method));
            }
        } finally {
            ex.close();
        }
    }

    private static byte[] listing(String bucket, Map<String, byte[]> objects) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            .append("<ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">")
            .append("<Name>").append(bucket).append("</Name><Prefix></Prefix><Marker></Marker>")
            .append("<MaxKeys>1000</MaxKeys><IsTruncated>false</IsTruncated>");
        synchronized (objects) {
            for (Map.Entry<String, byte[]> e : objects.entrySet()) {
                xml.append("<Contents><Key>").append(e.getKey()).append("</Key>")
                    .append("<LastModified>2022-02-25T11:45:00.000Z</LastModified>")
                    .append("<ETag>").append(etag(e.getValue())).append("</ETag><Size>").append(e.getValue().length).append("</Size>")
                    .append("<StorageClass>STANDARD</StorageClass></Contents>");
            }
        }
        return xml.append("</ListBucketResult>").toString().getBytes(StandardCharsets.UTF_8);
    }

    /** S3's ETag for a single-part upload: the quoted hex MD5 (the SDK checks it). */
    private static String etag(byte[] body) {
        try {
            return "\"" + HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(body)) + "\"";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] error(String code, String resource) {
        return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Error><Code>" + code + "</Code><Message>" + code
            + "</Message><Resource>" + resource + "</Resource></Error>").getBytes(StandardCharsets.UTF_8);
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().add("Content-Type", type);
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream os = ex.getResponseBody()) {
                os.write(body);
            }
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
