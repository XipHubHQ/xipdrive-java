package com.xiphub.xipdrive.sdk;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.xiphub.xipdrive.sdk.api.XipDriveApi;
import com.xiphub.xipdrive.sdk.model.ApiError;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Calls XipDrive's API. Each request to the API carries the key as Authorization, and Xip-Version
 * with the version of the document. A call that makes something takes the caller's
 * Idempotency-Key; the client makes up none. Unless the builder is told another time, a call waits
 * up to 90 seconds.
 *
 * <pre>{@code
 * XipDrive client = new XipDrive(System.getenv("XIPDRIVE_API_KEY"));
 * }</pre>
 */
public final class XipDrive extends XipDriveApi {

  /** The version of XipDrive's API this SDK was made for. */
  public static final String API_VERSION = ApiVersion.API_VERSION;

  // How long a call waits unless the builder is given another time.
  private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(90);

  /**
   * A client that calls https://api.xipdrive.com, where a call waits up to 90 seconds.
   *
   * @param apiKey your API key
   * @throws IllegalArgumentException when no key is given, or a header can't carry it
   */
  public XipDrive(String apiKey) {
    this(builder(apiKey).configured());
  }

  XipDrive(ApiClient configured) {
    super(configured);
  }

  /**
   * Starts a client that needs more than your API key.
   *
   * @param apiKey your API key
   * @return a builder whose {@link Builder#build()} makes the client
   * @throws IllegalArgumentException when no key is given, or a header can't carry it
   */
  public static Builder builder(String apiKey) {
    return new Builder(bearing(apiKey));
  }

  /**
   * Reads what the API said when it refused a call: its code and details.
   *
   * @param error what a call threw
   * @return the refusal, or empty where the error is not one
   */
  public static Optional<ApiError> refusal(ApiException error) {
    String body = error.getResponseBody();
    if (body == null) {
      return Optional.empty();
    }
    try {
      ApiError read = ApiClient.createDefaultObjectMapper().readValue(body, ApiError.class);
      return Optional.ofNullable(read).filter(refused -> refused.getError() != null);
    } catch (JsonProcessingException e) {
      return Optional.empty();
    }
  }

  // The one place the API key is kept: inside the function that puts it on a request. No field is
  // declared for it.
  private static Consumer<HttpRequest.Builder> bearing(String apiKey) {
    if (apiKey == null || apiKey.trim().isEmpty()) {
      throw new IllegalArgumentException("xipdrive: no API key");
    }
    // A key is printable ASCII with no space, whole. The JDK's own refusal of a header would quote
    // the value, the key with it.
    if (!apiKey.chars().allMatch(c -> c >= '!' && c <= '~')) {
      throw new IllegalArgumentException(
          "xipdrive: the API key holds a space, a line break or a non-ASCII character");
    }
    return request -> request.setHeader("Authorization", "Bearer " + apiKey);
  }

  // What each request gets as it leaves: the SDK's name and the version, and the key only where it
  // goes to the API.
  static Consumer<HttpRequest.Builder> signing(String origin, Consumer<HttpRequest.Builder> sign) {
    return request -> {
      request.setHeader("User-Agent", "xipdrive-java/" + Configuration.VERSION);
      request.setHeader("Xip-Version", API_VERSION);
      URI to = request.copy().build().uri();
      if (origin.equals(to.getScheme() + "://" + to.getRawAuthority())) {
        sign.accept(request);
      }
    };
  }

  // Where a client calls, one slash at its end gone: https, or http on this machine, by its name or
  // a loopback address written out, so that no name is looked up.
  private static URI address(String baseUrl) {
    String refused = "xipdrive: the base URL is not https";
    URI uri;
    try {
      uri = new URI(baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException(refused);
    }
    String host = uri.getHost();
    if (host == null) {
      throw new IllegalArgumentException(refused);
    }
    boolean local =
        host.equals("localhost")
            || host.equals("[::1]")
            || host.matches("127(\\.[0-9]{1,3}){3}");
    if (!"https".equalsIgnoreCase(uri.getScheme())
        && !(local && "http".equalsIgnoreCase(uri.getScheme()))) {
      throw new IllegalArgumentException(refused);
    }
    return uri;
  }

  /** What a client takes beside your API key. */
  public static final class Builder {

    private final Consumer<HttpRequest.Builder> sign;
    private URI baseUrl = URI.create(ApiVersion.ORIGIN);
    private HttpClient.Builder httpClient = HttpClient.newBuilder();
    private Duration timeout = DEFAULT_TIMEOUT;

    private Builder(Consumer<HttpRequest.Builder> sign) {
      this.sign = sign;
    }

    /**
     * Names where the API answers: https://api.xipdrive.com unless you name another. Your key is
     * sent to that address alone, over https, or over http on localhost.
     *
     * @param baseUrl where the API answers
     * @return this builder
     * @throws IllegalArgumentException if the base URL is not https
     */
    public Builder baseUrl(String baseUrl) {
      this.baseUrl = address(Objects.requireNonNull(baseUrl, "baseUrl"));
      return this;
    }

    /**
     * Sends each call with an HTTP client of your own making. It is set to follow no redirect.
     *
     * @param httpClient the builder of your HTTP client
     * @return this builder
     */
    public Builder httpClient(HttpClient.Builder httpClient) {
      this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
      return this;
    }

    /**
     * Sets how long a call waits for its answer.
     *
     * @param timeout the longest wait
     * @return this builder
     */
    public Builder timeout(Duration timeout) {
      this.timeout = Objects.requireNonNull(timeout, "timeout");
      return this;
    }

    /**
     * Makes the client.
     *
     * @return the client
     */
    public XipDrive build() {
      return new XipDrive(configured());
    }

    private ApiClient configured() {
      ApiClient client =
          new ApiClient(
              httpClient.followRedirects(HttpClient.Redirect.NEVER),
              ApiClient.createDefaultObjectMapper(),
              baseUrl.toString());
      int port = baseUrl.getPort();
      String origin =
          baseUrl.getScheme() + "://" + baseUrl.getHost() + (port == -1 ? "" : ":" + port);
      client.setRequestInterceptor(signing(origin, sign));
      client.setReadTimeout(timeout);
      return client;
    }
  }
}
