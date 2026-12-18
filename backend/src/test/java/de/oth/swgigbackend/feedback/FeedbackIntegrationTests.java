package de.oth.swgigbackend.feedback;

import com.jayway.jsonpath.JsonPath;
import de.oth.swgigbackend.feedback.persistence.FeedbackRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("cart-demo")
class FeedbackIntegrationTests {
    private static final String ROOT = "/feedback";
    private static final String TABLE_ONE = "Bearer demo-table-1";
    private static final String TABLE_TWO = "Bearer demo-table-2";
    private static final String CLOSED_TABLE = "Bearer demo-closed-table";

    @Autowired
    MockMvc mvc;

    @Autowired
    FeedbackRepository feedbacks;

    @BeforeEach
    void setUp() {
        feedbacks.deleteAll();
    }

    @Test
    void newSessionHasNoFeedback() throws Exception {
        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void createsFeedbackForOwnSessionAndNormalizesText() throws Exception {
        mvc.perform(post(ROOT)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":4,\"text\":\"  Very friendly service  \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.rating").value(4))
                .andExpect(jsonPath("$.text").value("Very friendly service"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].rating").value(4))
                .andExpect(jsonPath("$[0].text").value("Very friendly service"));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5})
    void acceptsRatingBoundariesWithoutText(int rating) throws Exception {
        mvc.perform(post(ROOT)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":%d}".formatted(rating)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(rating))
                .andExpect(jsonPath("$.text").value(nullValue()));
    }

    @Test
    void acceptsTextWithExactlyOneThousandCharacters() throws Exception {
        var text = "a".repeat(1000);
        mvc.perform(post(ROOT)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"text\":\"%s\"}".formatted(text)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.text").value(text));
    }

    @Test
    void keepsMultipleEntriesPerSession() throws Exception {
        create(TABLE_ONE, 5, "Great");
        create(TABLE_ONE, 2, "Slow");

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        assertThat(feedbacks.count()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"rating\":0}",
            "{\"rating\":6}",
            "{\"rating\":4.5}",
            "{\"rating\":\"good\"}",
            "{\"rating\":4,\"text\":\"not valid json\""
    })
    void rejectsInvalidInput(String body) throws Exception {
        mvc.perform(post(ROOT)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsTextLongerThanOneThousandCharacters() throws Exception {
        mvc.perform(post(ROOT)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"text\":\"%s\"}".formatted("a".repeat(1001))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void updatesOwnFeedbackAndBlanksText() throws Exception {
        var id = create(TABLE_ONE, 4, "Good");

        mvc.perform(put(ROOT + "/" + id)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":2,\"text\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rating").value(2))
                .andExpect(jsonPath("$.text").value(nullValue()));

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rating").value(2))
                .andExpect(jsonPath("$[0].text").value(nullValue()));
    }

    @Test
    void deleteHidesFeedbackButKeepsItForAudit() throws Exception {
        var id = create(TABLE_ONE, 3, "Okay");

        mvc.perform(delete(ROOT + "/" + id).header("Authorization", TABLE_ONE))
                .andExpect(status().isNoContent());

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(put(ROOT + "/" + id)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(ROOT + "/" + id).header("Authorization", TABLE_ONE))
                .andExpect(status().isNotFound());

        assertThat(feedbacks.findAll()).singleElement()
                .satisfies(feedback -> assertThat(feedback.isDeleted()).isTrue());
    }

    @Test
    void otherTableCannotSeeOrChangeFeedback() throws Exception {
        var id = create(TABLE_ONE, 5, "Praise for table one");

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_TWO))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(put(ROOT + "/" + id)
                        .header("Authorization", TABLE_TWO)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1,\"text\":\"Changed by other table\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(ROOT + "/" + id).header("Authorization", TABLE_TWO))
                .andExpect(status().isNotFound());

        mvc.perform(get(ROOT + "/current").header("Authorization", TABLE_ONE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].text").value("Praise for table one"));
    }

    @Test
    void closedSessionIsRejectedForAllOperations() throws Exception {
        var id = create(TABLE_ONE, 4, "Open session feedback");

        mvc.perform(get(ROOT + "/current").header("Authorization", CLOSED_TABLE))
                .andExpect(status().isConflict());
        mvc.perform(post(ROOT)
                        .header("Authorization", CLOSED_TABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5}"))
                .andExpect(status().isConflict());
        mvc.perform(put(ROOT + "/" + id)
                        .header("Authorization", CLOSED_TABLE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":1}"))
                .andExpect(status().isConflict());
        mvc.perform(delete(ROOT + "/" + id).header("Authorization", CLOSED_TABLE))
                .andExpect(status().isConflict());
    }

    @Test
    void missingOrInvalidTokenIsRejected() throws Exception {
        mvc.perform(get(ROOT + "/current"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/current").header("Authorization", "Bearer "))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/current").header("Authorization", "Basic abc"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT + "/current").header("Authorization", "Bearer unknown-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownFeedbackIdIsNotFound() throws Exception {
        var id = UUID.randomUUID();
        mvc.perform(put(ROOT + "/" + id)
                        .header("Authorization", TABLE_ONE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":3}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(ROOT + "/" + id).header("Authorization", TABLE_ONE))
                .andExpect(status().isNotFound());
    }

    private String create(String token, int rating, String text) throws Exception {
        var result = postFeedback(token, rating, text)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return JsonPath.read(result, "$.id");
    }

    private ResultActions postFeedback(String token, int rating, String text) throws Exception {
        var textJson = text == null ? "null" : "\"" + text + "\"";
        return mvc.perform(post(ROOT)
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":%d,\"text\":%s}".formatted(rating, textJson)));
    }
}
