package com.xiphub.xipdrive.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * No credential reaches a spec: scripts/test.sh takes every variable shaped like one from the
 * environment before a spec runs, and this holds that none is left. It reads the environment, not a
 * class, so it sits beside none. Only names are read.
 */
class EnvironmentTest {

  private static final Pattern CREDENTIAL =
      Pattern.compile(
          "^XIPDRIVE_|TOKEN|SECRET|PASSWORD|CREDENTIAL|AUTH|APIKEY|API_KEY|_KEYS?$|COOKIE|PRIVATE");

  @Test
  void noVariableShapedLikeACredentialIsLeft() {
    List<String> left =
        System.getenv().keySet().stream()
            .filter(name -> CREDENTIAL.matcher(name.toUpperCase(Locale.ROOT)).find())
            .sorted()
            .collect(Collectors.toList());

    assertEquals(List.of(), left);
  }
}
