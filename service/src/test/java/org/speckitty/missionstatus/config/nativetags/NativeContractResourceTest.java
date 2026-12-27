package org.speckitty.missionstatus.config.nativetags;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.speckitty.missionstatus.config.MissionStatusApplication;
import org.speckitty.missionstatus.testsupport.http.TestRuntime;

/** The classpath resources the code reads by name are present in the native image and are the bytes the service serves. */
@Tag("native")
@SpringBootTest(classes = MissionStatusApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class NativeContractResourceTest {

  private static final Path ROOT = NativeProject.create();

  /** The launcher's runtime over the root (spec-kitty-events#434), installed before the context starts. */
  private static TestRuntime runtime;

  @DynamicPropertySource
  static void project(DynamicPropertyRegistry registry) {
    runtime = TestRuntime.install(ROOT);
  }

  @Value("${local.server.port}")
  int port;

  @Autowired ResourceLoader resourceLoader;

  @Test
  void theBundledContractIsReadableAndTheDocumentIsServedUnchanged() throws Exception {
    Resource contract = resourceLoader.getResource("classpath:contract/openapi.yaml");
    assertThat(contract.exists()).isTrue();
    // no redaction (#436): the leak-pattern file is gone from the image
    assertThat(resourceLoader.getResource("classpath:leak-patterns.json").exists()).isFalse();

    HttpResponse<byte[]> served =
        HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/openapi.yaml")).header("Authorization", "Bearer " + runtime.token()).GET().build(), HttpResponse.BodyHandlers.ofByteArray());

    assertThat(served.statusCode()).isEqualTo(200);
    assertThat(served.body()).isEqualTo(contract.getContentAsByteArray());
  }
}
