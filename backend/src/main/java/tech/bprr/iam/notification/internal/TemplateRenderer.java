package tech.bprr.iam.notification.internal;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Logic-less {{placeholder}} rendering. Tenant templates override platform defaults; locale falls back to "en".
 * Values are HTML-escaped for email so event data can never inject markup.
 */
@Component
public class TemplateRenderer {

    private static final Pattern VAR = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_]+)\\s*}}");

    public record Rendered(String subject, String body) {
    }

    private final JdbcTemplate jdbc;

    TemplateRenderer(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Rendered> render(UUID tenantId, String key, String locale, Notification.Channel channel,
                                     Map<String, Object> vars) {
        String loc = locale == null ? "en" : locale;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT subject, body FROM notification.template
                WHERE template_key = ? AND channel = ? AND locale IN (?, 'en') AND (tenant_id = ? OR tenant_id IS NULL)
                ORDER BY (tenant_id IS NULL), (locale <> ?) LIMIT 1""", key, channel.name(), loc, tenantId, loc);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        boolean html = channel == Notification.Channel.EMAIL;
        String subject = (String) rows.getFirst().get("subject");
        return Optional.of(new Rendered(subject == null ? null : fill(subject, vars, false),
                fill((String) rows.getFirst().get("body"), vars, html)));
    }

    static String fill(String template, Map<String, Object> vars, boolean html) {
        Matcher m = VAR.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            Object v = vars.get(m.group(1));
            String value = v == null ? "" : String.valueOf(v);
            if (html) {
                value = HtmlUtils.htmlEscape(value);
            } else {
                value = value.replaceAll("[\\r\\n]+", " ");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
