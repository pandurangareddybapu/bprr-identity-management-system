package tech.bprr.iam.provisioning.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ScimTargetConnectorTest {

    private MockRestServiceServer server;
    private ScimTargetConnector scim;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://scim.example");
        server = MockRestServiceServer.bindTo(builder).build();
        scim = new ScimTargetConnector(builder.build());
    }

    @Test
    void createsUserWithCoreSchema() {
        server.expect(requestTo("https://scim.example/Users")).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"schemas":["urn:ietf:params:scim:schemas:core:2.0:User"],"userName":"jdoe",
                         "name":{"givenName":"John","familyName":"Doe"},
                         "emails":[{"value":"j@x.io","type":"work","primary":true}],"active":true}"""))
                .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"id\":\"abc\"}"));
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("userName", "jdoe");
        attrs.put("givenName", "John");
        attrs.put("familyName", "Doe");
        attrs.put("email", "j@x.io");
        assertThat(scim.create(attrs, true)).isEqualTo("abc");
        server.verify();
    }

    @Test
    void groupMembershipUsesPatchOps() {
        server.expect(requestTo("https://scim.example/Groups/g1")).andExpect(method(HttpMethod.PATCH))
                .andExpect(content().json("""
                        {"Operations":[{"op":"add","path":"members","value":[{"value":"u1"}]}]}"""))
                .andRespond(withSuccess());
        scim.addToGroup("u1", "g1");
        server.verify();
    }

    @Test
    void classifiesServerErrorsAsRetryableAndClientErrorsAsPermanent() {
        server.expect(requestTo("https://scim.example/Users/u1")).andRespond(withServerError());
        server.expect(requestTo("https://scim.example/Users/u2")).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> scim.setActive("u1", false)).isInstanceOfSatisfying(ConnectorException.class,
                e -> assertThat(e.retryable()).isTrue());
        assertThatThrownBy(() -> scim.setActive("u2", false)).isInstanceOfSatisfying(ConnectorException.class,
                e -> assertThat(e.retryable()).isFalse());
    }
}
