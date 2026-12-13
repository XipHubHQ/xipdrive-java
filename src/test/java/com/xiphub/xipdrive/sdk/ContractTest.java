package com.xiphub.xipdrive.sdk;

import static java.util.Map.entry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.xiphub.xipdrive.sdk.model.CompleteFileUpload;
import com.xiphub.xipdrive.sdk.model.CompleteUpload;
import com.xiphub.xipdrive.sdk.model.CreateUpload;
import com.xiphub.xipdrive.sdk.model.Event;
import com.xiphub.xipdrive.sdk.model.ImportAutofill;
import com.xiphub.xipdrive.sdk.model.ImportZip;
import com.xiphub.xipdrive.sdk.model.RedeliverEvent;
import com.xiphub.xipdrive.sdk.model.SetKeywords;
import com.xiphub.xipdrive.sdk.model.SetType;
import com.xiphub.xipdrive.sdk.model.SignUploadParts;
import com.xiphub.xipdrive.sdk.model.SpaceChangedEvent;
import com.xiphub.xipdrive.sdk.model.WebhookTestEvent;
import java.net.URI;
import java.net.http.HttpRequest;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * Each of the SDK's calls sends the request the API's document asks for: its method and path on the
 * document's server, the key as a bearer token, the version, and every parameter and body as the
 * document's schemas take them. The calls are typed by the SDK, so they compile only as the
 * generated code allows, and each request they send is read against the document itself. The
 * stand-in answers each with the document's own example, which the SDK reads.
 */
class ContractTest {

  private static final String ID = "01JCB5K2M3N4P5Q6R7S8T9V0W1";
  private static final String AT = "2026-11-02T14:05:09.100Z";
  private static final String KEY = "xd_key_live_example";
  private static final String LOCATION = "https://storage.example.com/content?signature=example";

  // One request of an operation, with arguments the document takes and, where it takes a body, the
  // document's example of it.
  private interface Call {
    void make(XipDrive client, String example) throws Exception;
  }

  private static <T> T body(String example, Class<T> type) throws Exception {
    return ApiClient.createDefaultObjectMapper().readValue(example, type);
  }

  private static final Map<String, Call> CALLS =
      Map.ofEntries(
          entry("getSpace", (client, example) -> client.getSpace(ID)),
          entry("listSpaceItems", (client, example) -> client.listSpaceItems(ID, 20, "cursor", null)),
          entry(
              "listFolderItems",
              (client, example) -> client.listFolderItems(ID, 20, null, "cursor")),
          entry("getItem", (client, example) -> client.getItem(ID)),
          entry("getFileContent", (client, example) -> client.getFileContent(ID, "true")),
          entry("listAuditEvents", (client, example) -> client.listAuditEvents(41L, 500)),
          entry("getAuditPublicKey", (client, example) -> client.getAuditPublicKey()),
          entry(
              "listEvents",
              (client, example) -> client.listEvents(20, null, null, "space.changed", AT, AT)),
          entry("getEvent", (client, example) -> client.getEvent(ID)),
          entry(
              "redeliverEvent",
              (client, example) ->
                  client.redeliverEvent(ID, "redeliver-1", body(example, RedeliverEvent.class))),
          entry("getFileKeywords", (client, example) -> client.getFileKeywords(ID)),
          entry("listKeywords", (client, example) -> client.listKeywords(20, null, null)),
          entry("listDocTypes", (client, example) -> client.listDocTypes(20, null, null)),
          entry(
              "setFileKeywords",
              (client, example) ->
                  client.setFileKeywords(ID, "set-1", body(example, SetKeywords.class))),
          entry(
              "setFileType",
              (client, example) -> client.setFileType(ID, "type-1", body(example, SetType.class))),
          entry(
              "createUpload",
              (client, example) ->
                  client.createUpload("create-1", body(example, CreateUpload.class))),
          entry(
              "signUploadParts",
              (client, example) ->
                  client.signUploadParts(ID, "sign-1", body(example, SignUploadParts.class))),
          entry(
              "completeUpload",
              (client, example) ->
                  client.completeUpload(ID, "complete-1", body(example, CompleteUpload.class))),
          entry("getPublication", (client, example) -> client.getPublication(ID)),
          entry(
              "createFileUpload",
              (client, example) ->
                  client.createFileUpload("open-1", body(example, CreateUpload.class))),
          entry(
              "signFileUploadParts",
              (client, example) ->
                  client.signFileUploadParts(ID, "sign-2", body(example, SignUploadParts.class))),
          entry(
              "completeFileUpload",
              (client, example) ->
                  client.completeFileUpload(
                      ID, "complete-2", body(example, CompleteFileUpload.class))),
          entry("listAutofillSets", (client, example) -> client.listAutofillSets(20, null, null)),
          entry(
              "importAutofillSet",
              (client, example) ->
                  client.importAutofillSet(ID, "import-1", body(example, ImportAutofill.class))),
          entry("getAutofillImport", (client, example) -> client.getAutofillImport(ID, ID)),
          entry(
              "importZip",
              (client, example) -> client.importZip("import-2", body(example, ImportZip.class))),
          entry("getImport", (client, example) -> client.getImport(ID)));

  private static XipDrive clientOf(StandIn standIn) {
    return XipDrive.builder(KEY).httpClient(standIn).build();
  }

  @Test
  void theSdkHasACallForEveryOperationItOffersAndNoOther() {
    Set<String> offered = new TreeSet<>();
    Contract.load().offered().forEach(operation -> offered.add(operation.id));
    Set<String> made = new TreeSet<>(CALLS.keySet());

    assertEquals(offered, made);

    Set<String> generated = new TreeSet<>();
    for (java.lang.reflect.Method method :
        com.xiphub.xipdrive.sdk.api.XipDriveApi.class.getDeclaredMethods()) {
      if (java.lang.reflect.Modifier.isPublic(method.getModifiers())
          && method.getName().endsWith("WithHttpInfo")) {
        generated.add(method.getName().replace("WithHttpInfo", ""));
      }
    }
    assertEquals(offered, generated);
  }

  @Test
  void theSdkNamesTheVersionTheDocumentIsTheOneXipVersionTakes() {
    Contract document = Contract.load();

    assertEquals(document.version, XipDrive.API_VERSION);
    for (Contract.Operation operation : document.offered()) {
      assertEquals(
          List.of(), document.versionRefused(operation, XipDrive.API_VERSION), operation.id);
    }
  }

  @Test
  void eachCallSendsItsRequestAsTheDocumentAsksAndReadsItsExample() throws Exception {
    Contract document = Contract.load();
    for (Contract.Operation operation : document.offered()) {
      StandIn standIn = StandIn.answering(operation.success, operation.example);
      if (operation.success == 302) {
        standIn.with("Location", LOCATION);
      }

      CALLS.get(operation.id).make(clientOf(standIn), operation.requestExample);

      assertEquals(1, standIn.requests.size(), operation.id);
      HttpRequest request = standIn.requests.get(0);
      assertEquals(
          List.of("Bearer " + KEY), request.headers().allValues("Authorization"), operation.id);
      Contract.Reading read = document.readRequest(request, XipDrive.API_VERSION);
      assertEquals(operation.id, read.id, request.uri().toString());
      assertEquals(List.of(), read.refused, operation.id);
      assertEquals(
          List.of(),
          document.readAnswer(operation, operation.success, operation.example),
          operation.id);
    }
  }

  @Test
  void eachBodyTheWebhooksPostIsTypedByTheSdk() throws Exception {
    Contract document = Contract.load();
    Map<String, Class<?>> typed =
        Map.of("space.changed", SpaceChangedEvent.class, "webhook.test", WebhookTestEvent.class);
    assertEquals(new TreeSet<>(typed.keySet()), new TreeSet<>(document.webhooks.keySet()));
    ObjectMapper json = ApiClient.createDefaultObjectMapper();

    for (Map.Entry<String, Class<?>> each : typed.entrySet()) {
      String name = each.getKey();
      String example = document.webhookExamples.get(name);
      Object body = json.readValue(example, each.getValue());
      JsonNode written = json.readTree(json.writeValueAsString(body));

      assertEquals(
          List.of(),
          document.check(
              document.webhooks.get(name), asInstants(written, json.readTree(example)), name),
          name);
      assertEquals(name, json.readValue(example, Event.class).getType());
    }
  }

  // Java writes a time with no more decimals than it needs, so each time written is held to the
  // example's at its place as an instant, and the example's own string takes its place.
  private static JsonNode asInstants(JsonNode written, JsonNode example) {
    if (written.isObject()) {
      ObjectNode members = (ObjectNode) written;
      written
          .fieldNames()
          .forEachRemaining(
              name -> members.set(name, asInstants(members.get(name), example.path(name))));
    } else if (written.isArray()) {
      ArrayNode items = (ArrayNode) written;
      for (int index = 0; index < items.size(); index++) {
        items.set(index, asInstants(items.get(index), example.path(index)));
      }
    } else if (written.isTextual()) {
      try {
        OffsetDateTime at = OffsetDateTime.parse(written.asText());
        assertEquals(at.toInstant(), OffsetDateTime.parse(example.asText()).toInstant());
        return TextNode.valueOf(example.asText());
      } catch (DateTimeParseException notATime) {
        return written;
      }
    }
    return written;
  }

  // The reader is held to failing too: each thing the document refuses in a request or an answer is
  // refused, by name, so that a spec reading the SDK's requests as fitting can fail.

  @Test
  void theReaderRefusesWhatARequestGetsWrong() {
    Contract document = Contract.load();
    String items = "https://api.xipdrive.com/folders/" + ID + "/items";

    Contract.Reading read =
        document.readRequest(
            HttpRequest.newBuilder(URI.create(items + "?limit=101&sort=name"))
                .header("Xip-Version", "2025-01-01")
                .build(),
            XipDrive.API_VERSION);

    assertEquals("listFolderItems", read.id);
    assertEquals(
        List.of(
            "Authorization is not one bearer key",
            "Xip-Version is not " + XipDrive.API_VERSION,
            "query limit is past its maximum of 100",
            "header Xip-Version is \"2025-01-01\", none of [\"2026-09-26\"]",
            "query sort is no parameter of listFolderItems"),
        read.refused);
  }

  @Test
  void theReaderRefusesWhatAnAnswerGetsWrong() {
    Contract document = Contract.load();
    Contract.Operation getSpace =
        document.offered().stream()
            .filter(operation -> operation.id.equals("getSpace"))
            .findFirst()
            .orElseThrow();

    List<String> refused = document.readAnswer(getSpace, 200, "{\"id\":\"" + ID + "\",\"x\":1}");

    assertFalse(refused.isEmpty());
    assertEquals(
        true, refused.contains("answer.title is missing"), () -> String.join("; ", refused));
    assertEquals(
        true, refused.contains("answer.x is no member it takes"), () -> String.join("; ", refused));
  }

  @Test
  void theReaderRefusesASchemaKeywordItDoesNotRead() throws Exception {
    Contract document = Contract.load();
    ObjectMapper json = new ObjectMapper();

    assertEquals(
        List.of("value: the contract reads no multipleOf, which its schema gives"),
        document.check(json.readTree("{\"multipleOf\":2}"), json.readTree("4"), "value"));
  }
}
