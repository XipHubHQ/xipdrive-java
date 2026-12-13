package com.xiphub.xipdrive.sdk;

import java.io.ByteArrayInputStream;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Flow;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/**
 * Stands in for the API: an HTTP client that sends nothing, keeps each request and answers it with
 * the next body it was given, the last one from then on.
 */
public final class StandIn implements HttpClient.Builder {

  /** Every request, in the order it was made. */
  public final List<HttpRequest> requests = new ArrayList<>();

  /** The redirect policy the client was last set to. */
  public HttpClient.Redirect redirect;

  private final int status;
  private final String[] bodies;
  private final Map<String, List<String>> answered = new HashMap<>();

  private StandIn(int status, String[] bodies) {
    this.status = status;
    this.bodies = bodies;
  }

  public static StandIn answering(int status, String... bodies) {
    return new StandIn(status, bodies);
  }

  /** Takes each request and never finishes answering it. */
  public static StandIn neverFinishing() {
    return new StandIn(200, new String[0]);
  }

  /** Answers each request with this header too. */
  public StandIn with(String name, String value) {
    answered.put(name, List.of(value));
    return this;
  }

  /** What a request carried. */
  public static String bodyOf(HttpRequest request) {
    HttpResponse.BodySubscriber<String> read =
        HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
    request
        .bodyPublisher()
        .orElseThrow()
        .subscribe(
            new Flow.Subscriber<ByteBuffer>() {
              @Override
              public void onSubscribe(Flow.Subscription subscription) {
                read.onSubscribe(subscription);
              }

              @Override
              public void onNext(ByteBuffer item) {
                read.onNext(List.of(item));
              }

              @Override
              public void onError(Throwable error) {
                read.onError(error);
              }

              @Override
              public void onComplete() {
                read.onComplete();
              }
            });
    return read.getBody().toCompletableFuture().join();
  }

  @Override
  public HttpClient.Builder followRedirects(HttpClient.Redirect policy) {
    redirect = policy;
    return this;
  }

  @Override
  public HttpClient.Builder cookieHandler(CookieHandler cookieHandler) {
    return this;
  }

  @Override
  public HttpClient.Builder connectTimeout(Duration duration) {
    return this;
  }

  @Override
  public HttpClient.Builder sslContext(SSLContext sslContext) {
    return this;
  }

  @Override
  public HttpClient.Builder sslParameters(SSLParameters sslParameters) {
    return this;
  }

  @Override
  public HttpClient.Builder executor(Executor executor) {
    return this;
  }

  @Override
  public HttpClient.Builder version(HttpClient.Version version) {
    return this;
  }

  @Override
  public HttpClient.Builder priority(int priority) {
    return this;
  }

  @Override
  public HttpClient.Builder proxy(ProxySelector proxySelector) {
    return this;
  }

  @Override
  public HttpClient.Builder authenticator(Authenticator authenticator) {
    return this;
  }

  @Override
  public HttpClient build() {
    return new Client();
  }

  private final class Client extends HttpClient {

    @Override
    public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
      throw new UnsupportedOperationException();
    }

    // The way each call is sent. The body is given as the SDK's own handler reads it, as a stream.
    @Override
    @SuppressWarnings("unchecked")
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(
        HttpRequest request, HttpResponse.BodyHandler<T> handler) {
      requests.add(request);
      if (bodies.length == 0) {
        return new CompletableFuture<>();
      }
      String body = bodies[Math.min(requests.size(), bodies.length) - 1];
      return CompletableFuture.completedFuture((HttpResponse<T>) new Answer(request, body));
    }

    @Override
    public <T> CompletableFuture<HttpResponse<T>> sendAsync(
        HttpRequest request,
        HttpResponse.BodyHandler<T> handler,
        HttpResponse.PushPromiseHandler<T> pushes) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<CookieHandler> cookieHandler() {
      return Optional.empty();
    }

    @Override
    public Optional<Duration> connectTimeout() {
      return Optional.empty();
    }

    @Override
    public Redirect followRedirects() {
      return redirect;
    }

    @Override
    public Optional<ProxySelector> proxy() {
      return Optional.empty();
    }

    @Override
    public SSLContext sslContext() {
      throw new UnsupportedOperationException();
    }

    @Override
    public SSLParameters sslParameters() {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Authenticator> authenticator() {
      return Optional.empty();
    }

    @Override
    public Version version() {
      return Version.HTTP_1_1;
    }

    @Override
    public Optional<Executor> executor() {
      return Optional.empty();
    }
  }

  private final class Answer implements HttpResponse<ByteArrayInputStream> {

    private final HttpRequest request;
    private final String body;

    private Answer(HttpRequest request, String body) {
      this.request = request;
      this.body = body;
    }

    @Override
    public int statusCode() {
      return status;
    }

    @Override
    public ByteArrayInputStream body() {
      return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public HttpHeaders headers() {
      return HttpHeaders.of(answered, (name, value) -> true);
    }

    @Override
    public HttpRequest request() {
      return request;
    }

    @Override
    public Optional<HttpResponse<ByteArrayInputStream>> previousResponse() {
      return Optional.empty();
    }

    @Override
    public Optional<SSLSession> sslSession() {
      return Optional.empty();
    }

    @Override
    public URI uri() {
      return request.uri();
    }

    @Override
    public HttpClient.Version version() {
      return HttpClient.Version.HTTP_1_1;
    }
  }
}
