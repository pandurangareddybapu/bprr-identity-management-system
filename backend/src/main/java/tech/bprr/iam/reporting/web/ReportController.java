package tech.bprr.iam.reporting.web;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tech.bprr.iam.reporting.internal.ReportService;
import tech.bprr.iam.shared.web.Csv;

@RestController
@RequestMapping("/api/v1/reports")
@PreAuthorize("hasAuthority('report:read')")
class ReportController {

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    Set<String> available() {
        return ReportService.REPORTS;
    }

    @GetMapping("/summary")
    Map<String, Object> summary() {
        return reports.summary();
    }

    @GetMapping("/{name}")
    List<Map<String, Object>> run(@PathVariable String name, @RequestParam(defaultValue = "30") int days) {
        return reports.run(name, days);
    }

    @GetMapping("/{name}/export")
    void export(@PathVariable String name, @RequestParam(defaultValue = "30") int days, HttpServletResponse response)
            throws IOException {
        List<Map<String, Object>> rows = reports.run(name, days);
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"report-" + name + ".csv\"");
        OutputStreamWriter w = new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8);
        if (!rows.isEmpty()) {
            w.write(Csv.row(new ArrayList<>(rows.getFirst().keySet())));
            for (Map<String, Object> r : rows) {
                w.write(Csv.row(new ArrayList<>(r.values())));
            }
        }
        w.flush();
    }
}
