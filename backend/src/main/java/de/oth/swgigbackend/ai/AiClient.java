package de.oth.swgigbackend.ai;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

/**
 * Asks a generative AI service for a text. Works with every provider that offers the common
 * "chat completions" REST API. Without a URL and a model nothing is sent.
 */
@Component
public class AiClient {
    private final RestClient client;
    private final String url;
    private final String token;
    private final String model;
    private final String reasoningEffort;

    public AiClient(@Value("${gig.ai.url:}") String url, @Value("${gig.ai.token:}") String token,
                    @Value("${gig.ai.model:}") String model,
                    @Value("${gig.ai.reasoning-effort:}") String reasoningEffort) {
        this.url = url;
        this.token = token;
        this.model = model;
        this.reasoningEffort = reasoningEffort.strip();
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(20));
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    /** The message never contains the answer of the provider, since that can repeat what a guest wrote. */
    public static class UnavailableException extends RuntimeException {
        UnavailableException(String reason) {
            super(reason);
        }
    }

    private record Message(String role, String content) {}

    private record Request(String model, List<Message> messages,
                           @JsonInclude(JsonInclude.Include.NON_EMPTY)
                           @JsonProperty("reasoning_effort") String reasoningEffort) {}

    private record Choice(Message message) {}

    private record Response(List<Choice> choices) {}

    /** Returns the answer without surrounding whitespace, never an empty one. */
    public String complete(String instructions, String text) {
        if (url.isBlank() || model.isBlank()) {
            throw new UnavailableException("Not configured");
        }
        var messages = List.of(new Message("system", instructions), new Message("user", text));
        var answer = answer(send(new Request(model, messages, reasoningEffort)));
        if (answer == null || answer.isBlank()) {
            throw new UnavailableException("Empty answer");
        }
        return answer.strip();
    }

    private Response send(Request request) {
        try {
            return client.post().uri(url)
                    // Local models usually need no token.
                    .headers(headers -> {
                        if (!token.isBlank()) headers.setBearerAuth(token);
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(Response.class);
        } catch (RestClientResponseException exception) {
            throw new UnavailableException("HTTP " + exception.getStatusCode().value());
        } catch (RestClientException exception) {
            throw new UnavailableException(exception.getClass().getSimpleName());
        }
    }

    private static String answer(Response response) {
        if (response == null || response.choices() == null || response.choices().isEmpty()) {
            return null;
        }
        var choice = response.choices().getFirst();
        return choice == null || choice.message() == null ? null : choice.message().content();
    }
}
