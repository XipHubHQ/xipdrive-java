#!/bin/sh
# Makes the SDK from openapi.json, the API's document: scripts/sdk-document.jq writes the document
# it is generated from, openapi-generator 7.17.0 generates the client from that with
# openapi-generator.yaml, this script has a download answer the address its 302 names and the audit
# trail its lines as they came, holds each call to its time whole, reads each answer as UTF-8, keeps
# the reader's own error out of what a call throws, writes the comments' characters back, and writes
# ApiVersion.java from the document's info.version and server. Nothing it writes is edited by hand.
# XipDrive.java and WholeCall.java are the SDK's own, which it leaves as they are. The generator is
# openapi-generator-cli on the PATH or, where OPENAPI_GENERATOR_JAR names one, that jar run by java.
# Nothing is fetched.
set -eu
cd "$(dirname "$0")/.."

sources=src/main/java/com/xiphub/xipdrive/sdk

generator() {
  if [ -n "${OPENAPI_GENERATOR_JAR:-}" ]; then
    java -jar "$OPENAPI_GENERATOR_JAR" "$@"
  else
    openapi-generator-cli "$@"
  fi
}
have=$(generator version)
if [ "$have" != 7.17.0 ]; then
  echo "openapi-generator is $have, and this SDK is generated with 7.17.0." >&2
  exit 1
fi

if ! version=$(jq -er '.info.version | select(test("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))' openapi.json); then
  echo "openapi.json's info.version is not a day, as 2026-09-26 is." >&2
  exit 1
fi
if ! origin=$(jq -er '.servers
  | select(length == 1 and (.[0] | keys) == ["url"])
  | .[0].url | select(test("^https://[a-z0-9.-]+$"))' openapi.json); then
  echo "openapi.json's servers aren't one https address." >&2
  exit 1
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
jq -f scripts/sdk-document.jq openapi.json > "$work/openapi.json"

# The Java files the last run wrote go first, so that one the document no longer makes doesn't stay.
if [ -f .openapi-generator/FILES ]; then
  grep -E '^src/main/java/([A-Za-z0-9_]+/)*[A-Za-z0-9_]+\.java$' .openapi-generator/FILES |
    while IFS= read -r file; do
      rm -f "./$file"
    done
fi

generator generate -g java -i "$work/openapi.json" -o . -c openapi-generator.yaml

# Each call is held to its time whole, and a reader's error never leaves it. As generated, a call is
# sent with Java's request timeout, which ends once the answer's headers are in, so each goes
# through WholeCall, the SDK's own, which waits for the whole answer within that time. The JSON
# reader's own error, which may quote the answer, would be thrown as the call's cause: an answer
# that can't be read, an empty one or null too, is thrown as an error that quotes nothing. And an
# answer's bytes became text by the machine's own character set, where the API writes UTF-8: each
# call's, and the error's for an answer that wasn't a success, are read as UTF-8. Each call of the
# generated document takes the first and the last, and the error and the import one each. Two calls
# answer otherwise: a download's 302 is its answer, the signed address in Location, and no other
# answer of a download's below 400 is one, its body in no error; and the audit trail's lines are
# answered as they came, each a JSON object, an empty range as an empty string. Or the run stops
# here.
calls=$(jq '[.paths[][] | objects | select(has("operationId"))] | length' "$work/openapi.json")
if ! awk -v calls="$calls" '
    /^import java\.nio\.channels\.Pipe;$/ {
      print
      print "import java.nio.charset.StandardCharsets;"
      imports++
      next
    }
    /ApiResponse<URI> getFileContentWithHttpInfo\(.*Map<String, String> headers\) throws ApiException [{]$/ {
      download = 1
    }
    /ApiResponse<String> listAuditEventsWithHttpInfo\(.*Map<String, String> headers\) throws ApiException [{]$/ {
      audit = 1
    }
    download && /^        if \(localVarResponse\.statusCode\(\)\/ 100 != 2\) [{]$/ {
      getline thrownLine
      getline closeLine
      if (thrownLine != "          throw getApiException(\"getFileContent\", localVarResponse);" ||
          closeLine != "        }") {
        print
        print thrownLine
        print closeLine
        next
      }
      print "        if (localVarResponse.statusCode() >= 200 && localVarResponse.statusCode() < 400"
      print "            && localVarResponse.statusCode() != 302) {"
      print "          localVarResponse.body().close();"
      print "          // The body is in no error: it may hold an address."
      print "          throw new ApiException("
      print "              localVarResponse.statusCode(), \"The answer could not be read.\");"
      print "        }"
      print "        if (localVarResponse.statusCode() != 302) {"
      print thrownLine
      print closeLine
      print "        localVarResponse.body().close();"
      print "        URI location;"
      print "        try {"
      print "          location = URI.create(localVarResponse.headers().firstValue(\"Location\").orElseThrow());"
      print "        } catch (RuntimeException unread) {"
      print "          // Nothing of the error is kept: it may quote the signed address."
      print "          throw new ApiException("
      print "              localVarResponse.statusCode(), \"The answer could not be read.\");"
      print "        }"
      print "        return new ApiResponse<URI>("
      print "            localVarResponse.statusCode(), localVarResponse.headers().map(), location);"
      download = 0
      redirected++
      skipping = 1
      next
    }
    skipping {
      if ($0 !~ /^      [}] finally [{]$/) {
        next
      }
      skipping = 0
    }
    /^    String body = response\.body\(\) == null \? null : new String\(response\.body\(\)\.readAllBytes\(\)\);$/ {
      print "    String body ="
      print "        response.body() == null"
      print "            ? null"
      print "            : new String(response.body().readAllBytes(), StandardCharsets.UTF_8);"
      thrown++
      next
    }
    /^        String responseBody = new String\(localVarResponse\.body\(\)\.readAllBytes\(\)\);$/ {
      print "        String responseBody ="
      print "            new String(localVarResponse.body().readAllBytes(), StandardCharsets.UTF_8);"
      decoded++
      next
    }
    /^      HttpResponse<InputStream> localVarResponse = memberVarHttpClient\.send\($/ {
      getline request
      getline handler
      if (request == "          localVarRequestBuilder.build()," &&
          handler == "          HttpResponse.BodyHandlers.ofInputStream());") {
        print "      HttpResponse<InputStream> localVarResponse ="
        print "          WholeCall.send(memberVarHttpClient, localVarRequestBuilder.build());"
        held++
        next
      }
      print
      print request
      print handler
      next
    }
    /^        [A-Za-z0-9]+ responseValue = responseBody\.isBlank\(\)\? null: memberVarObjectMapper\.readValue\(responseBody, new TypeReference<[A-Za-z0-9]+>\(\) [{][}]\);$/ {
      type = $1
      if (audit && type == "String") {
        print "        String responseValue = responseBody;"
        print "        for (String line : responseBody.split(\"\\n\")) {"
        print "          com.fasterxml.jackson.databind.JsonNode read = null;"
        print "          try {"
        print "            read = line.isBlank() ? memberVarObjectMapper.createObjectNode() : memberVarObjectMapper.readTree(line);"
        print "          } catch (IOException | RuntimeException unread) {"
        print "            // Nothing of the reader\047s error is kept: it may quote the answer."
        print "          }"
        print "          if (read == null || !read.isObject()) {"
        print "            throw new ApiException("
        print "                localVarResponse.statusCode(), \"The answer could not be read.\");"
        print "          }"
        print "        }"
        audit = 0
        lines++
        next
      }
      print "        " type " responseValue = null;"
      print "        try {"
      print "          responseValue = memberVarObjectMapper.readValue(responseBody, new TypeReference<" type ">() {});"
      print "        } catch (IOException | RuntimeException unread) {"
      print "          // Nothing of the reader\047s error is kept: it may quote the answer."
      print "        }"
      print "        if (responseValue == null) {"
      print "          throw new ApiException("
      print "              localVarResponse.statusCode(), \"The answer could not be read.\");"
      print "        }"
      quiet++
      next
    }
    { print }
    END {
      printf "calls %d: held %d, decoded %d, quiet %d, redirected %d, audit lines %d, error %d, import %d\n",
             calls, held, decoded, quiet, redirected, lines, thrown, imports > "/dev/stderr"
      exit !(calls > 0 && held == calls && decoded == calls - 1 && quiet == calls - 2 &&
             redirected == 1 && lines == 1 && thrown == 1 && imports == 1)
    }
  ' "$sources/api/XipDriveApi.java" > "$work/XipDriveApi.java"; then
  echo "openapi-generator wrote XipDriveApi another way: see how each call should be sent and read." >&2
  exit 1
fi
cat "$work/XipDriveApi.java" > "$sources/api/XipDriveApi.java"

# Puts OWN in place of the lines GENERATED, which must be in the file once, or the run stops here.
replace() {
  if ! GENERATED=$2 OWN=$3 awk '
      BEGIN { lines = split(ENVIRON["GENERATED"], want, "\n") }
      !at && $0 == want[1] {
        if (lines == 1) { print ENVIRON["OWN"]; replaced++ } else { at = 1 }
        next
      }
      at {
        if ($0 != want[++at]) exit 1
        if (at == lines) { print ENVIRON["OWN"]; replaced++; at = 0 }
        next
      }
      { print }
      END { exit replaced != 1 }
    ' "$1" > "$work/replaced"; then
    echo "openapi-generator wrote $1 another way: see how to $4." >&2
    exit 1
  fi
  cat "$work/replaced" > "$1"
}

# An error keeps a refusal of the API, read by the schema the document gives one, and nothing of any
# other answer, whatever its status: not its body and not its headers, which may hold an address or
# a key. No message quotes a body.
replace "$sources/api/XipDriveApi.java" \
'    String message = formatExceptionMessage(operationId, response.statusCode(), body);
    return new ApiException(response.statusCode(), message, response.headers(), body);
  }

  private String formatExceptionMessage(String operationId, int statusCode, String body) {
    if (body == null || body.isEmpty()) {
      body = "[no body]";
    }
    return operationId + " call failed with: " + statusCode + " - " + body;
  }' \
'    if (!refusal(body)) {
      return new ApiException(response.statusCode(), "The answer could not be read.");
    }
    String message = operationId + " call failed with: " + response.statusCode();
    return new ApiException(response.statusCode(), message, response.headers(), body);
  }

  // Whether an answer is a refusal of the API, by the schema the document gives one.
  private boolean refusal(String body) {
    com.fasterxml.jackson.databind.JsonNode error;
    try {
      error = memberVarObjectMapper.readTree(body).path("error");
    } catch (IOException | RuntimeException unread) {
      return false;
    }
    boolean whole =
        error.path("code").isTextual()
            && error.path("details").isArray()
            && error.path("request_id").isTextual()
            && error.path("doc_url").isTextual();
    for (com.fasterxml.jackson.databind.JsonNode detail : error.path("details")) {
      whole = whole && detail.path("path").isTextual();
    }
    return whole;
  }' \
  "keep a refusal and nothing of any other answer"

# The JSON reader takes the first value of an answer and leaves what follows it: an answer with
# anything after its value can't be read either.
if ! awk '
    { print }
    $0 == "    mapper.configure(DeserializationFeature.FAIL_ON_INVALID_SUBTYPE, false);" {
      print "    mapper.configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, true);"
      added++
    }
    END { exit added != 1 }
  ' "$sources/ApiClient.java" > "$work/ApiClient.java"; then
  echo "openapi-generator wrote ApiClient another way: see how to refuse what follows an answer." >&2
  exit 1
fi
cat "$work/ApiClient.java" > "$sources/ApiClient.java"

# The generator writes a comment's characters as HTML entities, and a type's angle brackets bare
# would break the Javadoc: each comment's entities are written back, a generic type inside {@code}.
# A download's @return is the document's own words for its address.
address=$(jq -er '.paths["/files/{file_id}/content"].get.responses["302"].headers.Location.description' openapi.json)
grep -E '^src/main/java/.*\.java$' .openapi-generator/FILES > "$work/java"
while IFS= read -r file; do
  awk -v address="$address" '
    /^[ \t]*\/[*]/ { inside = 1 }
    inside || /; \/\/ / {
      if ($0 ~ /[*]\//) {
        inside = 0
      }
      if ($0 ~ /^[ \t]*[*] @return URI$/) {
        sub(/URI$/, "")
        $0 = $0 address
      }
      while (match($0, /ApiResponse&lt;[A-Za-z0-9]+&gt;/)) {
        $0 = substr($0, 1, RSTART - 1) "{@code ApiResponse<" substr($0, RSTART + 15, RLENGTH - 19) ">}" \
             substr($0, RSTART + RLENGTH)
      }
      gsub(/&#39;/, "\047")
      gsub(/&quot;/, "\"")
      gsub(/&#x60;/, "`")
      gsub(/&#x3D;/, "=")
    }
    { print }
  ' "$file" > "$work/comments.java"
  cat "$work/comments.java" > "$file"
done < "$work/java"

# A part's upload address prints as *, as scripts/sdk-document.jq marks it.
for part in UploadPartsInner UploadPartUrlsPartsInner; do
  if ! grep -q -F 'sb.append("    url: ").append("*")' "$sources/model/$part.java"; then
    echo "openapi-generator prints $part's url: see how to keep it from being printed." >&2
    exit 1
  fi
done

if grep -rn -E 'java\.util\.logging|Logger|System\.(out|err)|printStackTrace|TODO|FIXME|&(lt|gt|amp|quot|#x?[0-9A-Fa-f]+);' src/main/java; then
  echo "openapi-generator wrote a line that logs, a marker or an HTML entity: see how to leave it out." >&2
  exit 1
fi

cat > "$sources/ApiVersion.java" <<EOF
/* Generated by scripts/generate.sh from openapi.json's info.version and server. Do not edit. */

package com.xiphub.xipdrive.sdk;

/** The version of XipDrive's API this SDK is made from, and where it answers. */
final class ApiVersion {
  /** The version each request names in its Xip-Version header. */
  static final String API_VERSION = "$version";

  static final String ORIGIN = "$origin";

  private ApiVersion() {}
}
EOF
