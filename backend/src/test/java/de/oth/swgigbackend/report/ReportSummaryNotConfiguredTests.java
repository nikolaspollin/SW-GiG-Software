package de.oth.swgigbackend.report;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.report.persistence.ReportAiSummaryRepository;
import de.oth.swgigbackend.report.persistence.ReportSnapshotRepository;
import de.oth.swgigbackend.report.persistence.SavedReportRepository;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US39: without AI configuration a summary request fails cleanly and leaves the report untouched. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:report-summary-no-ai;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data", "demo-accounts"})
@WithManagerSession
class ReportSummaryNotConfiguredTests {
    @Autowired private MockMvc mvc;
    @Autowired private SavedReportRepository reports;
    @Autowired private ReportAiSummaryRepository summaries;
    @Autowired private ReportSnapshotRepository snapshots;
    @Autowired private StaffRepository accounts;

    @BeforeEach
    void setUp() {
        summaries.deleteAll();
        snapshots.deleteAll();
        reports.deleteAll();
    }

    @Test
    void reportsServiceUnavailableAndKeepsTheReport() throws Exception {
        var manager = user(new StaffUserDetails(accounts.findByEmail("manager@gig.local").orElseThrow()));
        String created = mvc.perform(post("/reports").with(manager).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Ohne KI","fromDate":"2020-01-01","untilDate":"2020-01-31","filters":[]}"""))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String reportId = JsonPath.read(created, "$.id");

        mvc.perform(post("/reports/" + reportId + "/summaries").with(manager))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(
                        "Die KI-Zusammenfassung ist derzeit nicht verfügbar. Die Auswertung bleibt unverändert."));
        assertThat(summaries.count()).isZero();
        assertThat(snapshots.count()).isZero();
        mvc.perform(get("/reports/" + reportId).with(manager))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.name").value("Ohne KI"));
    }
}
