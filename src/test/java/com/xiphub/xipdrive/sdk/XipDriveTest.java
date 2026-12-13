package com.xiphub.xipdrive.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The client: it starts only with a key a header can carry, calls https addresses and this machine's
 * alone, sends the key only there, names itself and the version it is made from, prints no key,
 * follows no redirect, stops a call at its time and reads a refusal in the API's words.
 */
class XipDriveTest {

  private static final String KEY = "xd_key_live_example";
  private static final String ID = "01JCB5K2M3N4P5Q6R7S8T9V0W1";
  private static final String ITEM =
      "{\"id\":\"" + ID + "\",\"type\":\"file\",\"name\":\"notes.txt\"}";
  private static final String REFUSAL =
      "{\"error\":{\"code\":\"authentication_failed\",\"details\":[],\"request_id\":\""
          + ID
          + "\",\"doc_url\":\"https://developer.xipdrive.com/docs/api/\"}}";

  private static XipDrive clientOf(StandIn standIn) {
    return XipDrive.builder(KEY).httpClient(standIn).build();
  }

  @Test
  void refusesToStartWithoutAKey() {
    for (String key : new String[] {null, "", "  "}) {
      IllegalArgumentException refused =
          assertThrows(IllegalArgumentException.class, () -> new XipDrive(key));

      assertEquals("xipdrive: no API key", refused.getMessage());
    }
  }

  @Test
  void refusesAKeyAHeaderCannotCarryWithoutQuotingIt() {
    for (String key : new String[] {"example-key\n", "example key", "example-kéy"}) {
      IllegalArgumentException refused =
          assertThrows(IllegalArgumentException.class, () -> XipDrive.builder(key));

      assertEquals(
          "xipdrive: the API key holds a space, a line break or a non-ASCII character",
          refused.getMessage());
    }
  }

  @Test
  void refusesABaseUrlThatIsNotHttps() {
    for (String url :
        new String[] {
          "http://api.xipdrive.com",
          "ftp://api.xipdrive.com",
          "http://localhost.example.com",
          "http://127.0.0.1.example.com",
          "https:api.xipdrive.com",
          "api.xipdrive.com",
          "not an address"
        }) {
      IllegalArgumentException refused =
          assertThrows(
              IllegalArgumentException.class, () -> XipDrive.builder(KEY).baseUrl(url), url);

      assertEquals("xipdrive: the base URL is not https", refused.getMessage(), url);
    }
  }

  @Test
  void callsTheApisOwnAddressUnlessGivenAnotherAndSendsTheKeyThere() throws ApiException {
    Map<String, String> expected =
        Map.of(
            "https://api.example.com/", "https://api.example.com/items/" + ID,
            "http://localhost:8080", "http://localhost:8080/items/" + ID,
            "http://127.0.0.1:3000", "http://127.0.0.1:3000/items/" + ID,
            "http://[::1]:3000", "http://[::1]:3000/items/" + ID);
    StandIn usual = StandIn.answering(200, ITEM);

    clientOf(usual).getItem(ID);

    assertEquals("https://api.xipdrive.com/items/" + ID, usual.requests.get(0).uri().toString());
    for (Map.Entry<String, String> each : expected.entrySet()) {
      StandIn other = StandIn.answering(200, ITEM);
      XipDrive.builder(KEY).baseUrl(each.getKey()).httpClient(other).build().getItem(ID);

      HttpRequest sent = other.requests.get(0);
      assertEquals(each.getValue(), sent.uri().toString());
      assertEquals(List.of("Bearer " + KEY), sent.headers().allValues("Authorization"));
    }
  }

  @Test
  void eachRequestCarriesTheKeyTheVersionAndTheSdksName() throws ApiException {
    StandIn standIn = StandIn.answering(200, ITEM);

    clientOf(standIn).getItem(ID, Map.of("Authorization", "Bearer another"));

    HttpHeaders sent = standIn.requests.get(0).headers();
    assertEquals(List.of("Bearer " + KEY), sent.allValues("Authorization"));
    assertEquals(List.of(XipDrive.API_VERSION), sent.allValues("Xip-Version"));
    assertEquals(List.of("xipdrive-java/" + Configuration.VERSION), sent.allValues("User-Agent"));
  }

  @Test
  void theKeyGoesNowhereButTheApi() {
    String api = "https://api.xipdrive.com";
    Map<String, Optional<String>> expected =
        Map.of(
            api + "/items/" + ID, Optional.of("Bearer " + KEY),
            "http://api.xipdrive.com/items", Optional.empty(),
            "https://api.xipdrive.com.example.com/items", Optional.empty(),
            "https://api.xipdrive.com:8443/items", Optional.empty(),
            "https://example.com/items", Optional.empty());

    expected.forEach(
        (address, authorization) -> {
          HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(address));
          XipDrive.signing(api, sent -> sent.setHeader("Authorization", "Bearer " + KEY))
              .accept(request);

          assertEquals(authorization, request.build().headers().firstValue("Authorization"));
        });
  }

  @Test
  void followsNoRedirectWhateverTheHttpClientGivenSays() {
    StandIn standIn = StandIn.answering(200, ITEM);
    standIn.followRedirects(HttpClient.Redirect.ALWAYS);

    clientOf(standIn);

    assertEquals(HttpClient.Redirect.NEVER, standIn.redirect);
  }

  @Test
  void aFilesContentIsAnsweredAsTheAddressItsRedirectNames() throws ApiException {
    String address = "https://storage.example.com/content?signature=example";
    StandIn standIn = StandIn.answering(302, "").with("Location", address);

    URI content = clientOf(standIn).getFileContent(ID, null);

    assertEquals(URI.create(address), content);
    assertEquals(1, standIn.requests.size());
    assertEquals(
        "https://api.xipdrive.com/files/" + ID + "/content",
        standIn.requests.get(0).uri().toString());
  }

  @Test
  void aRedirectWithNoAddressItCanReadIsAnErrorThatQuotesNone() {
    for (StandIn standIn :
        new StandIn[] {
          StandIn.answering(302, ""),
          StandIn.answering(302, "").with("Location", "https://example.com/a signature=example")
        }) {
      ApiException thrown =
          assertThrows(ApiException.class, () -> clientOf(standIn).getFileContent(ID, null));

      assertEquals("The answer could not be read.", thrown.getMessage());
      assertEquals(null, thrown.getCause());
    }
  }

  @Test
  void aDownloadsOtherAnswersAreErrorsThatQuoteNothing() {
    for (int status : new int[] {200, 204, 301, 303, 307, 308, 403, 500}) {
      StandIn standIn =
          StandIn.answering(status, "https://storage.example.com/a?signature=example");

      ApiException thrown =
          assertThrows(ApiException.class, () -> clientOf(standIn).getFileContent(ID, null));

      assertEquals("The answer could not be read.", thrown.getMessage());
      assertEquals(status, thrown.getCode());
      assertEquals(null, thrown.getResponseBody());
      assertEquals(null, thrown.getResponseHeaders());
      assertEquals(null, thrown.getCause());
    }
  }

  @Test
  void aCallWaitsNinetySecondsUnlessToldAnotherTime() throws ApiException {
    StandIn usual = StandIn.answering(200, ITEM);
    StandIn shorter = StandIn.answering(200, ITEM);

    clientOf(usual).getItem(ID);
    XipDrive.builder(KEY).timeout(Duration.ofSeconds(5)).httpClient(shorter).build().getItem(ID);

    assertEquals(Optional.of(Duration.ofSeconds(90)), usual.requests.get(0).timeout());
    assertEquals(Optional.of(Duration.ofSeconds(5)), shorter.requests.get(0).timeout());
  }

  @Test
  void aCallWhoseAnswerNeverEndsStopsAtItsTime() {
    XipDrive client =
        XipDrive.builder(KEY)
            .timeout(Duration.ofMillis(50))
            .httpClient(StandIn.neverFinishing())
            .build();

    ApiException thrown = assertThrows(ApiException.class, () -> client.getItem(ID));

    assertInstanceOf(HttpTimeoutException.class, thrown.getCause());
  }

  @Test
  void printingTheClientShowsNoKey() {
    assertFalse(new XipDrive(KEY).toString().contains(KEY));
    assertFalse(XipDrive.builder(KEY).toString().contains(KEY));
  }

  @Test
  void aRefusalIsReadInTheApisWords() {
    StandIn standIn = StandIn.answering(401, REFUSAL);

    ApiException thrown = assertThrows(ApiException.class, () -> clientOf(standIn).getItem(ID));

    assertEquals(401, thrown.getCode());
    assertEquals(
        "authentication_failed", XipDrive.refusal(thrown).orElseThrow().getError().getCode());
    assertEquals("getItem call failed with: 401", thrown.getMessage());
  }

  @Test
  void anAnswerThatIsNoRefusalLeavesNothingButItsStatus() {
    for (int status : new int[] {301, 307, 400, 401, 404, 429, 500, 502, 503}) {
      for (String body :
          new String[] {
            "",
            "null",
            "[]",
            "{}",
            "<html>signature=example</html>",
            "{\"message\":\"signature=example\"}",
            "{\"error\":{\"code\":\"signature=example\"}}",
            REFUSAL.replace("\"details\":[]", "\"details\":[{}]"),
            REFUSAL + " signature=example"
          }) {
        StandIn standIn =
            StandIn.answering(status, body)
                .with("Location", "https://storage.example.com/a?signature=example");

        ApiException thrown = assertThrows(ApiException.class, () -> clientOf(standIn).getItem(ID));

        assertEquals("The answer could not be read.", thrown.getMessage(), body);
        assertEquals(status, thrown.getCode(), body);
        assertEquals(null, thrown.getResponseBody(), body);
        assertEquals(null, thrown.getResponseHeaders(), body);
        assertEquals(null, thrown.getCause(), body);
        assertEquals(Optional.empty(), XipDrive.refusal(thrown), body);
      }
    }
  }
}
