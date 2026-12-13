package com.xiphub.xipdrive.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.LongNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads what the SDK sends and is answered against the API's document, openapi.json, as the
 * repository holds it: the operation a request is, and each thing in it the document refuses, from
 * its address, its key and its version to each parameter and its body; and what in an answer or an
 * event's body the document's schema refuses. It reads the schema keywords the document uses, and
 * refuses a schema with one it doesn't read, so that a document that comes to say more than this
 * reads fails the specs rather than passing unread.
 */
final class Contract {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern BEARER = Pattern.compile("^Bearer \\S+$");
  private static final Pattern PATH_PARAMETER = Pattern.compile("\\{([^}]+)\\}");
  private static final Set<String> ANNOTATIONS =
      Set.of("description", "title", "default", "examples", "format");
  private static final List<String> METHODS =
      List.of("get", "put", "post", "delete", "options", "head", "patch", "trace");

  private final JsonNode raw;
  private final URI server;

  /** The document's info.version, the version of the API it is. */
  final String version;

  /** The document's operations, by their paths in order and the method within each. */
  final List<Operation> operations = new ArrayList<>();

  /** The schema of the body each event posts, by the event's name. */
  final Map<String, JsonNode> webhooks = new TreeMap<>();

  /** The example of each of those bodies, by the event's name. */
  final Map<String, String> webhookExamples = new TreeMap<>();

  /** One operation of the document. */
  static final class Operation {
    String id;
    String method;
    String path;
    /** The first status of 2xx or 3xx it answers. */
    int success;
    /** The body the document gives as that answer's example, empty where it carries none. */
    String example = "";
    /** The example the document gives of the body it takes, empty where it takes none. */
    String requestExample = "";
    /** Whether a team's API key is what it takes. */
    boolean takesKey;

    private final Map<String, JsonNode> parameters = new LinkedHashMap<>();
    private final List<String> names = new ArrayList<>();
    private JsonNode body;
    private JsonNode responses;
    private Pattern pattern;
  }

  /** What a request reads as: its operation's id, and what the document refuses in it. */
  static final class Reading {
    final String id;
    final List<String> refused;

    private Reading(String id, List<String> refused) {
      this.id = id;
      this.refused = refused;
    }
  }

  static Contract load() {
    try {
      return new Contract(JSON.readTree(Path.of("openapi.json").toFile()));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private Contract(JsonNode raw) {
    this.raw = raw;
    this.version = raw.path("info").path("version").asText();
    this.server = URI.create(raw.path("servers").path(0).path("url").asText());
    for (String route : sorted(raw.path("paths"))) {
      JsonNode item = raw.path("paths").path(route);
      for (String method : METHODS) {
        if (item.has(method)) {
          operations.add(operation(route, method, item, item.path(method)));
        }
      }
    }
    for (String name : sorted(raw.path("webhooks"))) {
      JsonNode post = raw.path("webhooks").path(name).path("post");
      webhooks.put(name, bodySchema(post));
      webhookExamples.put(name, example(post.path("requestBody")));
    }
  }

  /**
   * The operations the SDK offers: each one a team's API key can call, by the document's security,
   * but those of the pinning standard at /pins, which its own clients speak.
   */
  List<Operation> offered() {
    List<Operation> offered = new ArrayList<>();
    for (Operation operation : operations) {
      if (operation.takesKey
          && !operation.path.equals("/pins")
          && !operation.path.startsWith("/pins/")) {
        offered.add(operation);
      }
    }
    return offered;
  }

  private Operation operation(String route, String method, JsonNode item, JsonNode entry) {
    Operation operation = new Operation();
    operation.method = method.toUpperCase(java.util.Locale.ROOT);
    operation.path = route;
    operation.id = entry.path("operationId").asText();
    JsonNode security = entry.has("security") ? entry.get("security") : raw.path("security");
    operation.takesKey = security.size() == 1 && security.get(0).has("apiKey");
    for (JsonNode owner : List.of(item, entry)) {
      for (JsonNode value : owner.path("parameters")) {
        JsonNode parameter = resolve(value);
        operation.parameters.put(
            parameter.path("in").asText() + ":" + parameter.path("name").asText(), parameter);
      }
    }
    if (entry.has("requestBody")) {
      operation.body = bodySchema(entry);
      operation.requestExample = example(entry.path("requestBody"));
    }
    operation.responses = entry.path("responses");
    for (String status : sorted(operation.responses)) {
      if (status.matches("[23][0-9]{2}")) {
        operation.success = Integer.parseInt(status);
        break;
      }
    }
    operation.example = example(operation.responses.path(String.valueOf(operation.success)));

    // The path on the document's server, each {name} in it a segment of its own.
    Matcher names = PATH_PARAMETER.matcher(route);
    while (names.find()) {
      operation.names.add(names.group(1));
    }
    StringBuilder pattern = new StringBuilder("^");
    String[] parts = PATH_PARAMETER.split(server.getPath() + route, -1);
    for (int index = 0; index < parts.length; index++) {
      if (index > 0) {
        pattern.append("([^/]+)");
      }
      pattern.append(Pattern.quote(parts[index]));
    }
    operation.pattern = Pattern.compile(pattern.append('$').toString());
    return operation;
  }

  // The example an answer or a body gives: a text as it is, any other value as the JSON it writes.
  private String example(JsonNode holder) {
    JsonNode content = resolve(holder).path("content");
    for (String type : sorted(content)) {
      JsonNode example = content.path(type).path("example");
      if (!example.isMissingNode()) {
        return example.isTextual() ? example.asText() : example.toString();
      }
    }
    return "";
  }

  private JsonNode bodySchema(JsonNode entry) {
    JsonNode media = resolve(entry.path("requestBody")).path("content").path("application/json");
    if (media.isMissingNode()) {
      throw new IllegalStateException("a body in openapi.json is not JSON");
    }
    return media.path("schema");
  }

  // The object a $ref names, if the value holds one, or the value.
  private JsonNode resolve(JsonNode value) {
    JsonNode found = value;
    while (found.has("$ref")) {
      found = pointer(found.get("$ref").asText());
    }
    return found;
  }

  private JsonNode pointer(String ref) {
    JsonNode found = ref.startsWith("#/") ? raw.at(ref.substring(1)) : null;
    if (found == null || !found.isObject()) {
      throw new IllegalStateException(ref + " names nothing in the document");
    }
    return found;
  }

  private Operation find(HttpRequest request, Map<String, String> values) {
    URI to = request.uri();
    if (!server.getScheme().equals(to.getScheme())
        || !server.getRawAuthority().equals(to.getRawAuthority())) {
      return null;
    }
    for (Operation operation : operations) {
      Matcher match = operation.pattern.matcher(to.getRawPath());
      if (operation.method.equals(request.method()) && match.matches()) {
        for (int index = 0; index < operation.names.size(); index++) {
          values.put(operation.names.get(index), decoded(match.group(index + 1)));
        }
        return operation;
      }
    }
    return null;
  }

  private static String decoded(String text) {
    return URLDecoder.decode(text, StandardCharsets.UTF_8);
  }

  /**
   * Reads a request against the document, version the version its Xip-Version must name. No refusal
   * where it fits.
   */
  Reading readRequest(HttpRequest request, String version) {
    Map<String, String> values = new LinkedHashMap<>();
    Operation operation = find(request, values);
    List<String> refused = new ArrayList<>();
    if (operation == null) {
      refused.add(request.method() + " " + request.uri() + " is no operation of the document");
      return new Reading("", refused);
    }
    List<String> keys = request.headers().allValues("Authorization");
    if (keys.size() != 1 || !BEARER.matcher(keys.get(0)).matches()) {
      refused.add("Authorization is not one bearer key");
    }
    if (!request.headers().allValues("Xip-Version").equals(List.of(version))) {
      refused.add("Xip-Version is not " + version);
    }

    Map<String, List<String>> query = new TreeMap<>();
    if (request.uri().getRawQuery() != null) {
      for (String pair : request.uri().getRawQuery().split("&")) {
        String[] sides = pair.split("=", 2);
        query
            .computeIfAbsent(decoded(sides[0]), name -> new ArrayList<>())
            .add(sides.length > 1 ? decoded(sides[1]) : "");
      }
    }
    Set<String> takesQuery = new TreeSet<>();
    for (JsonNode parameter : operation.parameters.values()) {
      String name = parameter.path("name").asText();
      String in = parameter.path("in").asText();
      List<String> given = List.of();
      if (in.equals("query")) {
        takesQuery.add(name);
        given = query.getOrDefault(name, List.of());
      } else if (in.equals("header")) {
        given = request.headers().allValues(name);
      } else if (in.equals("path") && values.containsKey(name)) {
        given = List.of(values.get(name));
      }
      String at = in + " " + name;
      if (given.isEmpty()) {
        if (parameter.path("required").asBoolean()) {
          refused.add(at + " is missing");
        }
      } else if (given.size() > 1) {
        refused.add(at + " is sent " + given.size() + " times");
      } else {
        refused.addAll(checkText(parameter.path("schema"), given.get(0), at));
      }
    }
    for (String name : query.keySet()) {
      if (!takesQuery.contains(name)) {
        refused.add("query " + name + " is no parameter of " + operation.id);
      }
    }

    String body = request.bodyPublisher().isPresent() ? StandIn.bodyOf(request) : "";
    if (operation.body != null) {
      if (!request.headers().firstValue("Content-Type").orElse("").startsWith("application/json")) {
        refused.add("the body is not sent as JSON");
      }
      JsonNode value = parsed(body);
      if (value == null) {
        refused.add("the body is no JSON");
      } else {
        refused.addAll(check(operation.body, value, "body"));
      }
    } else if (!body.isEmpty()) {
      refused.add("a body the operation takes none of");
    }
    return new Reading(operation.id, refused);
  }

  /**
   * Reads an answer against the document: what in it the operation's answer for its status refuses.
   * An empty body is an answer that carries none.
   */
  List<String> readAnswer(Operation operation, int status, String body) {
    JsonNode answer = operation.responses.path(String.valueOf(status));
    if (answer.isMissingNode()) {
      return List.of(operation.id + " gives no " + status);
    }
    JsonNode content = resolve(answer).path("content");
    if (content.isMissingNode()) {
      return body.isEmpty() ? List.of() : List.of(operation.id + " carries no body");
    }
    List<String> refused = new ArrayList<>();
    if (content.has("application/x-ndjson")) {
      JsonNode schema = content.path("application/x-ndjson").path("schema");
      int number = 0;
      for (String line : body.split("\n")) {
        number++;
        JsonNode value = parsed(line);
        if (value == null) {
          refused.add("line " + number + " is no JSON");
        } else {
          refused.addAll(check(schema, value, "line " + number));
        }
      }
      return refused;
    }
    JsonNode value = parsed(body);
    if (value == null) {
      return List.of(operation.id + "'s answer is no JSON");
    }
    return check(content.path("application/json").path("schema"), value, "answer");
  }

  private static JsonNode parsed(String text) {
    try {
      JsonNode value = JSON.readTree(text);
      return value == null || value.isMissingNode() ? null : value;
    } catch (IOException unread) {
      return null;
    }
  }

  /** What the operation's Xip-Version parameter refuses in version. */
  List<String> versionRefused(Operation operation, String version) {
    JsonNode parameter = operation.parameters.get("header:Xip-Version");
    if (parameter == null) {
      return List.of(operation.id + " takes no Xip-Version");
    }
    return checkText(parameter.path("schema"), version, "header Xip-Version");
  }

  // A parameter's text, read as its schema's type, against the schema.
  private List<String> checkText(JsonNode schema, String text, String at) {
    if (resolve(schema).path("type").asText().equals("integer")) {
      if (!text.matches("-?[0-9]+")) {
        return List.of(at + " is " + text + ", no integer");
      }
      return check(schema, LongNode.valueOf(Long.parseLong(text)), at);
    }
    return check(schema, TextNode.valueOf(text), at);
  }

  /** What the schema refuses in value, each at its place from at; none where it fits. */
  List<String> check(JsonNode schema, JsonNode value, String at) {
    List<String> refused = new ArrayList<>();
    for (String keyword : sorted(schema)) {
      JsonNode rule = schema.get(keyword);
      switch (keyword) {
        case "$ref":
          refused.addAll(check(pointer(rule.asText()), value, at));
          break;
        case "type":
          if (!hasType(rule, value)) {
            refused.add(at + " is not of the type " + rule);
          }
          break;
        case "enum":
          boolean listed = false;
          for (JsonNode allowed : rule) {
            listed |= allowed.equals(value);
          }
          if (!listed) {
            refused.add(at + " is " + value + ", none of " + rule);
          }
          break;
        case "const":
          if (!rule.equals(value)) {
            refused.add(at + " is " + value + ", not " + rule);
          }
          break;
        case "minLength":
        case "maxLength":
          if (value.isTextual()) {
            int length = value.asText().codePointCount(0, value.asText().length());
            if (keyword.equals("minLength") ? length < rule.asInt() : length > rule.asInt()) {
              refused.add(at + " is past its " + keyword + " of " + rule);
            }
          }
          break;
        case "pattern":
          if (value.isTextual() && !Pattern.compile(rule.asText()).matcher(value.asText()).find()) {
            refused.add(at + " is not of the pattern " + rule);
          }
          break;
        case "minimum":
        case "maximum":
        case "exclusiveMinimum":
          if (value.isNumber()) {
            int order = value.decimalValue().compareTo(rule.decimalValue());
            if (keyword.equals("minimum") && order < 0
                || keyword.equals("maximum") && order > 0
                || keyword.equals("exclusiveMinimum") && order <= 0) {
              refused.add(at + " is past its " + keyword + " of " + rule);
            }
          }
          break;
        case "minItems":
        case "maxItems":
          if (value.isArray()
              && (keyword.equals("minItems")
                  ? value.size() < rule.asInt()
                  : value.size() > rule.asInt())) {
            refused.add(at + " is past its " + keyword + " of " + rule);
          }
          break;
        case "items":
          if (value.isArray()) {
            for (int index = 0; index < value.size(); index++) {
              refused.addAll(check(rule, value.get(index), at + "[" + index + "]"));
            }
          }
          break;
        case "properties":
          if (value.isObject()) {
            for (String name : sorted(rule)) {
              if (value.has(name)) {
                refused.addAll(check(rule.get(name), value.get(name), at + "." + name));
              }
            }
          }
          break;
        case "required":
          if (value.isObject()) {
            for (JsonNode name : rule) {
              if (!value.has(name.asText())) {
                refused.add(at + "." + name.asText() + " is missing");
              }
            }
          }
          break;
        case "additionalProperties":
          if (value.isObject()) {
            for (String name : sorted(value)) {
              if (schema.path("properties").has(name)) {
                continue;
              }
              if (rule.isObject()) {
                refused.addAll(check(rule, value.get(name), at + "." + name));
              } else if (!rule.asBoolean()) {
                refused.add(at + "." + name + " is no member it takes");
              }
            }
          }
          break;
        case "propertyNames":
          if (value.isObject()) {
            for (String name : sorted(value)) {
              refused.addAll(check(rule, TextNode.valueOf(name), at + " name " + name));
            }
          }
          break;
        case "anyOf":
        case "oneOf":
          int fits = 0;
          for (JsonNode member : rule) {
            fits += check(member, value, at).isEmpty() ? 1 : 0;
          }
          if (keyword.equals("anyOf") ? fits == 0 : fits != 1) {
            refused.add(at + " fits " + fits + " of its " + keyword);
          }
          break;
        default:
          if (!ANNOTATIONS.contains(keyword)) {
            refused.add(at + ": the contract reads no " + keyword + ", which its schema gives");
          }
      }
    }
    return refused;
  }

  private static boolean hasType(JsonNode rule, JsonNode value) {
    if (rule.isArray()) {
      for (JsonNode name : rule) {
        if (isType(name.asText(), value)) {
          return true;
        }
      }
      return false;
    }
    return isType(rule.asText(), value);
  }

  private static boolean isType(String name, JsonNode value) {
    switch (name) {
      case "null":
        return value.isNull();
      case "boolean":
        return value.isBoolean();
      case "string":
        return value.isTextual();
      case "number":
        return value.isNumber();
      case "integer":
        return value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0;
      case "array":
        return value.isArray();
      case "object":
        return value.isObject();
      default:
        return false;
    }
  }

  private static List<String> sorted(JsonNode object) {
    TreeSet<String> names = new TreeSet<>();
    for (Iterator<String> each = object.fieldNames(); each.hasNext(); ) {
      names.add(each.next());
    }
    return new ArrayList<>(names);
  }
}
