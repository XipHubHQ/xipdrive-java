package com.xiphub.xipdrive.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xiphub.xipdrive.sdk.model.CompleteFileUpload;
import com.xiphub.xipdrive.sdk.model.CompleteFileUploadPartsInner;
import com.xiphub.xipdrive.sdk.model.CreateUpload;
import com.xiphub.xipdrive.sdk.model.Event;
import com.xiphub.xipdrive.sdk.model.FileKeywords;
import com.xiphub.xipdrive.sdk.model.Item;
import com.xiphub.xipdrive.sdk.model.Keywords;
import com.xiphub.xipdrive.sdk.model.SetKeywords;
import com.xiphub.xipdrive.sdk.model.SetKeywordsSetInner;
import com.xiphub.xipdrive.sdk.model.SetType;
import com.xiphub.xipdrive.sdk.model.Upload;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * What is sent and what is read: an answer that has gained a member or a value is still read, a
 * member set to null is sent apart from one left out, a part's upload address isn't printed, and an
 * answer that can't be read is quoted by no error.
 */
class AnswersTest {

  private static final String ID = "01JCB5K2M3N4P5Q6R7S8T9V0W1";
  private static final String AT = "2026-11-02T14:05:09.123Z";
  private static final ObjectMapper JSON = new ObjectMapper();

  private static XipDrive clientOf(StandIn standIn) {
    return XipDrive.builder("xd_key_live_example").httpClient(standIn).build();
  }

  private static JsonNode sent(StandIn standIn, int index) throws JsonProcessingException {
    return JSON.readTree(StandIn.bodyOf(standIn.requests.get(index)));
  }

  private static CompleteFileUpload upload() {
    return new CompleteFileUpload()
        .name("notes.txt")
        .parts(List.of(new CompleteFileUploadPartsInner().partNumber(1).etag("example")));
  }

  @Test
  void anAnswerThatGainsAMemberAndAValueIsRead() throws ApiException {
    String body =
        "{\"id\":\"" + ID + "\",\"type\":\"shortcut\",\"name\":\"notes.txt\",\"parent_id\":null,"
            + "\"scan\":\"quarantined\",\"starred\":true}";

    Item item = clientOf(StandIn.answering(200, body)).getItem(ID);

    assertEquals("shortcut", item.getType());
    assertEquals("quarantined", item.getScan());
    assertNull(item.getParentId());
  }

  @Test
  void aSizePastThirtyTwoBitsIsReadAndSent() throws ApiException, JsonProcessingException {
    long size = 3_000_000_000L;
    String file =
        "{\"id\":\"" + ID + "\",\"type\":\"file\",\"name\":\"notes.txt\",\"size_bytes\":" + size + "}";
    StandIn upload = StandIn.answering(201, "{\"id\":\"" + ID + "\",\"size_bytes\":" + size + "}");

    Item item = clientOf(StandIn.answering(200, file)).getItem(ID);
    Upload opened = clientOf(upload).createFileUpload("open-1", new CreateUpload().sizeBytes(size));

    assertEquals(Long.valueOf(size), item.getSizeBytes());
    assertEquals(Long.valueOf(size), opened.getSizeBytes());
    assertEquals(size, sent(upload, 0).path("size_bytes").longValue());
  }

  @Test
  void anEventOfATypeTheSdkWasMadeBeforeIsReadWithItsData() throws ApiException {
    String body =
        "{\"id\":\"" + ID + "\",\"type\":\"file.signed\",\"api_version\":\"2026-09-26\","
            + "\"created_at\":\"" + AT + "\",\"data\":{\"file_id\":\"" + ID + "\"}}";

    Event event = clientOf(StandIn.answering(200, body)).getEvent(ID);

    assertEquals("file.signed", event.getType());
    assertEquals(Map.of("file_id", ID), event.getData());
  }

  @Test
  void theAuditTrailsLinesAreAnsweredAsTheyCame() throws ApiException {
    String lines = "{\"kind\":\"event\",\"seq\":41}\n{\"kind\":\"checkpoint\",\"seq\":41}\n";

    assertEquals(lines, clientOf(StandIn.answering(200, lines)).listAuditEvents(40L, 500));
    assertEquals("", clientOf(StandIn.answering(200, "")).listAuditEvents(41L, 500));
  }

  @Test
  void aKeywordOfEveryKindIsReadAndOfOneTheSdkWasMadeBefore() throws ApiException {
    String body =
        "{\"data\":["
            + "{\"id\":\"" + ID + "\",\"name\":\"Amount\",\"kind\":\"money\",\"currency\":\"USD\"},"
            + "{\"id\":\"" + ID + "\",\"name\":\"State\",\"kind\":\"list\","
            + "\"options\":[{\"id\":\"" + ID + "\",\"name\":\"Open\"}]},"
            + "{\"id\":\"" + ID + "\",\"name\":\"Stars\",\"kind\":\"rating\"}],"
            + "\"has_more\":false,\"next_cursor\":null,\"previous_cursor\":null}";

    Keywords keywords = clientOf(StandIn.answering(200, body)).listKeywords(null, null, null);

    assertEquals("USD", keywords.getData().get(0).getCurrency());
    assertEquals("Open", keywords.getData().get(1).getOptions().get(0).getName());
    assertEquals("rating", keywords.getData().get(2).getKind());
  }

  @Test
  void aFilesKeywordIsItsValueOrItsMask() throws ApiException {
    String body =
        "{\"values\":["
            + "{\"keyword_id\":\"" + ID + "\",\"name\":\"Amount\",\"kind\":\"money\","
            + "\"value\":{\"amount_minor\":1250,\"currency\":\"USD\"}},"
            + "{\"keyword_id\":\"" + ID + "\",\"name\":\"Account\",\"kind\":\"text\","
            + "\"masked\":\"0001\"}]}";

    FileKeywords keywords = clientOf(StandIn.answering(200, body)).getFileKeywords(ID);

    assertEquals(
        Map.of("amount_minor", 1250, "currency", "USD"), keywords.getValues().get(0).getValue());
    assertEquals("0001", keywords.getValues().get(1).getMasked());
    assertNull(keywords.getValues().get(1).getValue());
  }

  @Test
  void aKeywordsValueIsSentAsItIsGiven() throws ApiException, JsonProcessingException {
    StandIn standIn = StandIn.answering(200, "{\"values\":[]}");

    clientOf(standIn)
        .setFileKeywords(
            ID,
            "set-1",
            new SetKeywords()
                .addSetItem(new SetKeywordsSetInner().keywordId(ID).value("AC0001"))
                .addSetItem(new SetKeywordsSetInner().keywordId(ID).value(12))
                .addSetItem(
                    new SetKeywordsSetInner()
                        .keywordId(ID)
                        .value(Map.of("amount_minor", 1250, "currency", "USD"))));

    JsonNode set = sent(standIn, 0).path("set");
    assertEquals("AC0001", set.path(0).path("value").textValue());
    assertEquals(12, set.path(1).path("value").intValue());
    assertEquals(1250, set.path(2).path("value").path("amount_minor").intValue());
  }

  @Test
  void aCompletedUploadNamesNoTypeOnlyWhenTold() throws ApiException, JsonProcessingException {
    StandIn standIn = StandIn.answering(201, "{\"id\":\"" + ID + "\"}");

    clientOf(standIn).completeFileUpload(ID, "complete-1", upload());
    clientOf(standIn).completeFileUpload(ID, "complete-2", upload().docTypeId(null));
    clientOf(standIn).completeFileUpload(ID, "complete-3", upload().docTypeId(ID));

    assertFalse(sent(standIn, 0).has("doc_type_id"));
    assertTrue(sent(standIn, 1).path("doc_type_id").isNull());
    assertEquals(ID, sent(standIn, 2).path("doc_type_id").textValue());
  }

  @Test
  void aTypeIsTakenOffOnlyWhenNullIsSaid() throws ApiException, JsonProcessingException {
    StandIn standIn = StandIn.answering(200, "{\"values\":[]}");

    clientOf(standIn).setFileType(ID, "type-1", new SetType());
    clientOf(standIn).setFileType(ID, "type-2", new SetType().docTypeId(null));

    assertFalse(sent(standIn, 0).has("doc_type_id"));
    assertTrue(sent(standIn, 1).path("doc_type_id").isNull());
    assertTrue(sent(standIn, 1).has("doc_type_id"));
  }

  @Test
  void aPartsUploadAddressIsNotPrinted() throws ApiException {
    String body =
        "{\"id\":\"" + ID + "\",\"size_bytes\":1,\"part_size_bytes\":16777216,\"part_count\":1,"
            + "\"expires_at\":\"" + AT + "\",\"parts\":[{\"part_number\":1,"
            + "\"url\":\"https://uploads.example.com/part-1?signature=example\","
            + "\"expires_at\":\"" + AT + "\"}]}";

    Upload upload =
        clientOf(StandIn.answering(201, body)).createFileUpload("open-1", new CreateUpload());

    assertTrue(upload.getParts().get(0).getUrl().contains("signature=example"));
    assertFalse(upload.toString().contains("signature=example"));
    assertFalse(upload.getParts().get(0).toString().contains("signature=example"));
  }

  @Test
  void anAnswerThatIsNoAuditTrailIsQuotedByNoError() {
    for (String body :
        new String[] {
          "<html>signature=example</html>",
          "{\"kind\":\"event\",\"seq\":41}\nsignature=example\n",
          "{\"kind\":\"event\",\"seq\":41} signature=example\n",
          "\"signature=example\""
        }) {
      ApiException thrown =
          assertThrows(
              ApiException.class,
              () -> clientOf(StandIn.answering(200, body)).listAuditEvents(40L, 500));

      assertEquals("The answer could not be read.", thrown.getMessage(), body);
      assertNull(thrown.getResponseBody(), body);
      assertNull(thrown.getResponseHeaders(), body);
      assertNull(thrown.getCause(), body);
    }
  }

  @Test
  void anAnswerThatCannotBeReadIsQuotedByNoError() {
    String trailed = "{\"id\":\"" + ID + "\"} signature=example";
    for (String body : new String[] {"<html>signature=example</html>", trailed, "", "null"}) {
      ApiException thrown =
          assertThrows(
              ApiException.class, () -> clientOf(StandIn.answering(200, body)).getItem(ID));

      assertEquals("The answer could not be read.", thrown.getMessage(), body);
      assertNull(thrown.getResponseBody(), body);
      assertNull(thrown.getResponseHeaders(), body);
      assertNull(thrown.getCause(), body);
    }
  }
}
