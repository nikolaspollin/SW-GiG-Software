package de.oth.swgigbackend.email;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

/**
 * Sends plain text emails through the REST API of Brevo (https://developers.brevo.com).
 * Without an API token and a sender address nothing is sent.
 */
@Component
public class EmailClient {
    private final RestClient client;
    private final String url;
    private final String token;
    private final String sender;

    public EmailClient(@Value("${gig.email.url:https://api.brevo.com/v3/smtp/email}") String url,
                       @Value("${gig.email.token:}") String token,
                       @Value("${gig.email.sender:}") String sender) {
        this.url = url;
        this.token = token;
        this.sender = sender;
        var requests = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        requests.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    public static class NotConfiguredException extends RuntimeException {
        NotConfiguredException() {
            super("Set gig.email.token and gig.email.sender to send emails.");
        }
    }

    private record Sender(String name, String email) {}

    private record Recipient(String email) {}

    private record Message(Sender sender, List<Recipient> to, String subject, String textContent) {}

    /** Returns once the email service accepted the message, otherwise throws. */
    public void send(String recipient, String subject, String text) {
        if (token.isBlank() || sender.isBlank()) {
            throw new NotConfiguredException();
        }
        client.post().uri(url)
                .header("api-key", token)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new Message(new Sender("GIG", sender), List.of(new Recipient(recipient)), subject, text))
                .retrieve()
                .toBodilessEntity();
    }
}
