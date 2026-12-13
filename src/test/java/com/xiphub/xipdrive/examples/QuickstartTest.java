package com.xiphub.xipdrive.examples;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xiphub.xipdrive.sdk.ApiException;
import com.xiphub.xipdrive.sdk.StandIn;
import com.xiphub.xipdrive.sdk.XipDrive;
import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The quickstart says every item of every page, only reads, and stops at the API's refusal. */
class QuickstartTest {

  private static final String FOLDER = "01JCB6R4M5N6P7Q8R9S0T1V2W3";
  private static final String ID = "01JCB6S8E9F0G1H2J3K4M5N6P7";

  private static XipDrive clientOf(StandIn standIn) {
    return XipDrive.builder("xd_key_live_example").httpClient(standIn).build();
  }

  private static String page(String type, String name, String nextCursor) throws Exception {
    Map<String, Object> page = new java.util.HashMap<>();
    page.put("data", List.of(Map.of("id", ID, "type", type, "name", name)));
    page.put("has_more", nextCursor != null);
    page.put("next_cursor", nextCursor);
    page.put("previous_cursor", null);
    return new ObjectMapper().writeValueAsString(page);
  }

  @Test
  void saysEveryItemOfEveryPageAndOnlyReads() throws Exception {
    StandIn standIn =
        StandIn.answering(200, page("folder", "Board", "next"), page("file", "Notes.txt", null));
    List<String> lines = new ArrayList<>();

    int said = Quickstart.list(clientOf(standIn), FOLDER, lines::add);

    assertEquals(2, said);
    assertEquals(List.of("folder\t" + ID + "\tBoard", "file\t" + ID + "\tNotes.txt"), lines);
    assertEquals(2, standIn.requests.size());
    assertEquals(
        "starting_after=next", standIn.requests.get(1).uri().getRawQuery(), "the second page");
    for (HttpRequest request : standIn.requests) {
      assertEquals("GET", request.method());
      assertEquals("/folders/" + FOLDER + "/items", request.uri().getPath());
    }
  }

  @Test
  void theApisRefusalStopsIt() {
    String refusal =
        "{\"error\":{\"code\":\"forbidden\",\"details\":[],\"request_id\":\""
            + ID
            + "\",\"doc_url\":\"https://developer.xipdrive.com/docs/api/\"}}";
    StandIn standIn = StandIn.answering(403, refusal);
    List<String> lines = new ArrayList<>();

    ApiException thrown =
        assertThrows(
            ApiException.class, () -> Quickstart.list(clientOf(standIn), FOLDER, lines::add));

    assertEquals("forbidden", XipDrive.refusal(thrown).orElseThrow().getError().getCode());
    assertEquals(List.of(), lines);
  }
}
