package com.xiphub.xipdrive.examples;

import com.xiphub.xipdrive.sdk.ApiException;
import com.xiphub.xipdrive.sdk.XipDrive;
import com.xiphub.xipdrive.sdk.model.ApiError;
import com.xiphub.xipdrive.sdk.model.Item;
import com.xiphub.xipdrive.sdk.model.Items;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Lists a team folder's folders and files with a key that reaches the folder, from a clone of this
 * repository:
 *
 * <pre>
 *   XIPDRIVE_API_KEY=xd_key_live_… XIPDRIVE_FOLDER_ID=… mvn -q test-compile exec:java
 * </pre>
 *
 * <p>It only reads.
 */
public final class Quickstart {

  private Quickstart() {}

  public static void main(String[] args) {
    try {
      XipDrive client = new XipDrive(System.getenv("XIPDRIVE_API_KEY"));
      list(client, System.getenv("XIPDRIVE_FOLDER_ID"), System.out::println);
    } catch (ApiException refused) {
      Optional<ApiError> refusal = XipDrive.refusal(refused);
      System.err.println(
          refusal.map(error -> "refused: " + error.getError().getCode()).orElse(refused.getMessage()));
      System.exit(1);
    } catch (IllegalArgumentException wrong) {
      System.err.println(wrong.getMessage());
      System.exit(1);
    }
  }

  /**
   * Says each item of the folder, oldest first, a page at a time, and answers how many it said. The
   * API's refusal stops it, thrown as its {@link ApiException}.
   */
  static int list(XipDrive client, String folderId, Consumer<String> say) throws ApiException {
    int said = 0;
    String cursor = null;
    Items page;
    do {
      page = client.listFolderItems(folderId, null, cursor, null);
      for (Item item : page.getData()) {
        say.accept(item.getType() + "\t" + item.getId() + "\t" + item.getName());
        said++;
      }
      cursor = page.getNextCursor();
    } while (page.getHasMore() && cursor != null);
    return said;
  }
}
