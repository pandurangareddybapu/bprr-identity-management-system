package tech.bprr.iam.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;

class BulkCsvParserTest {

    @Test
    void parsesQuotedFieldsEscapedQuotesAndCrlf() throws Exception {
        List<List<String>> rows = BulkOperationService.parse(new StringReader(
                "type,username,displayName\r\nEMPLOYEE,jdoe,\"Doe, \"\"JJ\"\" John\"\r\nGUEST,g1,\"multi\nline\"\n"));
        assertThat(rows).hasSize(3);
        assertThat(rows.get(1)).containsExactly("EMPLOYEE", "jdoe", "Doe, \"JJ\" John");
        assertThat(rows.get(2).get(2)).isEqualTo("multi\nline");
    }
}
