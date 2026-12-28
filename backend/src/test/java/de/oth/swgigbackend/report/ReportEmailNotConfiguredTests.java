package de.oth.swgigbackend.report;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.security.StaffUserDetails;
import de.oth.swgigbackend.security.WithManagerSession;
import de.oth.swgigbackend.staff.persistence.StaffRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** US34 (F17): without mail credentials the send endpoint answers 503 and the report stays. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:report-mail-missing;DB_CLOSE_DELAY=-1",
        "gig.email.token=", "gig.email.sender="})
@AutoConfigureMockMvc
@ActiveProfiles({"cart-demo", "demo-data", "demo-accounts"})
@WithManagerSession
class ReportEmailNotConfiguredTests {
    @Autowired private MockMvc mvc;
    @Autowired private StaffRepository accounts;

    @Test
    void reportsMissingMailConfiguration() throws Exception {
        var manager = user(new StaffUserDetails(accounts.findByEmail("manager@gig.local").orElseThrow()));
        String created = mvc.perform(post("/reports").with(manager).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Ohne Mail","fromDate":"2020-01-01","untilDate":"2020-01-31","filters":[]}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mvc.perform(post("/reports/" + id + "/send").with(manager).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipient\":\"manager@example.com\",\"version\":0}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.detail").value("Der E-Mail-Versand ist nicht eingerichtet."));
        mvc.perform(get("/reports/" + id).with(manager)).andExpect(status().isOk())
                .andExpect(jsonPath("$.report.name").value("Ohne Mail"));
    }
}
