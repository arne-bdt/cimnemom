package io.github.arnebdt.cimnemom.web;

import java.io.IOException;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandler;
import java.net.http.HttpResponse.PushPromiseHandler;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;

/**
 * An HTTP client for requests between services. Only GET and HEAD use a connection again.
 *
 * <p>In Java 25, the client can lose an answer on a connection that it uses again (JDK-8357639, corrected in Java 26). The error
 * message is "header parser received no bytes". The server did the request, thus a repetition could do a write two times. Java
 * itself repeats GET and HEAD. All other requests get a client of their own, and thus a new connection.
 */
// [impl->dsn~store-client~3]
public final class ServiceClient extends HttpClient {

    private static final Set<String> REPEATED = Set.of("GET", "HEAD");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private final HttpClient.Builder builder;
    private final HttpClient shared;

    /** @param builder the settings of the client. This object must be its only user. */
    public ServiceClient(HttpClient.Builder builder) {
        this.builder = builder.version(Version.HTTP_1_1).executor(THREADS);
        shared = builder.build();
    }

    public ServiceClient() {
        this(HttpClient.newBuilder());
    }

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, BodyHandler<T> handler) throws IOException, InterruptedException {
        var client = client(request);
        try {
            return client.send(request, handler);
        } finally {
            release(client);
        }
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler) {
        return sendAsync(request, handler, null);
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, BodyHandler<T> handler, PushPromiseHandler<T> pushes) {
        var client = client(request);
        try {
            return client.sendAsync(request, handler, pushes);
        } finally {
            release(client);
        }
    }

    private HttpClient client(HttpRequest request) {
        return REPEATED.contains(request.method()) ? shared : builder.build();
    }

    /** The client of one request ends after the last byte of the answer. */
    private void release(HttpClient client) {
        if (client != shared) {
            client.shutdown();
        }
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
        return shared.cookieHandler();
    }

    @Override
    public Optional<Duration> connectTimeout() {
        return shared.connectTimeout();
    }

    @Override
    public Redirect followRedirects() {
        return shared.followRedirects();
    }

    @Override
    public Optional<ProxySelector> proxy() {
        return shared.proxy();
    }

    @Override
    public SSLContext sslContext() {
        return shared.sslContext();
    }

    @Override
    public SSLParameters sslParameters() {
        return shared.sslParameters();
    }

    @Override
    public Optional<Authenticator> authenticator() {
        return shared.authenticator();
    }

    @Override
    public Version version() {
        return shared.version();
    }

    @Override
    public Optional<Executor> executor() {
        return shared.executor();
    }
}
