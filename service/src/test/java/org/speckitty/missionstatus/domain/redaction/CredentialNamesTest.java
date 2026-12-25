package org.speckitty.missionstatus.domain.redaction;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** #411: the names that denote a credential, and ordinary names that only mention one (CredentialNames' rule). */
class CredentialNamesTest {

  @ParameterizedTest
  @ValueSource(strings = {"password", "passwd", "secret", "token", "apikey", "credential", "credentials", "api_key", "apiKey", "APIKey",
      "api-key", "clientSecret", "client_secret", "private_key", "privateKey", "AUTH_TOKEN", "authToken", "access_key", "aws_secret_access_key",
      "db.password", "github-token", "refresh_token", "userPassword"})
  void namesThatDenoteACredentialAreDropped(String name) {
    assertThat(CredentialNames.denotesCredential(name)).as(name).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"token_count", "api_key_present", "secret_santa", "tokens_used", "password_hint", "key", "api", "reviewer",
      "keyboard", "tokenizer", "secretary", "", "___", "max_tokens", "api_key_id"})
  void ordinaryNamesAreKept(String name) {
    assertThat(CredentialNames.denotesCredential(name)).as(name).isFalse();
  }
}
