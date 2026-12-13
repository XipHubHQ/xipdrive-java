package com.xiphub.xipdrive.sdk.api;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Sends a call and holds the whole of it, the answer's body too, to the call's time. Java's own
 * request timeout ends once the answer's headers are in, so an answer that stalls after them would
 * be waited for without end.
 */
final class WholeCall {

  private WholeCall() {}

  // The answer with its body read, within the time the request was given. A request given none
  // waits without a limit, as Java's own send does.
  static HttpResponse<InputStream> send(HttpClient client, HttpRequest request)
      throws IOException, InterruptedException {
    Optional<Duration> time = request.timeout();
    CompletableFuture<HttpResponse<InputStream>> sent =
        client.sendAsync(
            request,
            head ->
                HttpResponse.BodySubscribers.mapping(
                    HttpResponse.BodySubscribers.ofByteArray(), ByteArrayInputStream::new));
    try {
      return time.isPresent() ? sent.get(time.get().toMillis(), TimeUnit.MILLISECONDS) : sent.get();
    } catch (TimeoutException late) {
      sent.cancel(true);
      throw new HttpTimeoutException("request timed out");
    } catch (InterruptedException interrupted) {
      sent.cancel(true);
      throw interrupted;
    } catch (ExecutionException failed) {
      Throwable why = failed.getCause();
      if (why instanceof IOException) {
        throw (IOException) why;
      }
      throw new IOException(why.getMessage(), why);
    }
  }
}
