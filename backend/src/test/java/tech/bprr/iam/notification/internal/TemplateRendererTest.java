package tech.bprr.iam.notification.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class TemplateRendererTest {

    @Test
    void escapesHtmlForEmailAndStripsNewlinesForText() {
        Map<String, Object> vars = Map.of("title", "<script>alert(1)</script>", "name", "A\r\nB");
        assertThat(TemplateRenderer.fill("<b>{{title}}</b>", vars, true))
                .isEqualTo("<b>&lt;script&gt;alert(1)&lt;/script&gt;</b>");
        assertThat(TemplateRenderer.fill("Hi {{ name }} {{missing}}!", vars, false)).isEqualTo("Hi A B !");
    }
}
