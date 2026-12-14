package org.tumsda.tdcmis.operations;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.tumsda.tdcmis.auth.AppPrincipal;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "tumsda.database.enabled", havingValue = "true")
public class CommunicationService {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<JavaMailSender> mailSenders;
    private final String smtpHost;
    private final String smtpFrom;
    private final String smtpUsername;
    private final String smsProvider;
    private final String smsApiKey;
    private final String smsUsername;
    private final String smsSenderId;
    private final String twilioSid;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public CommunicationService(
            JdbcTemplate jdbcTemplate,
            ObjectProvider<JavaMailSender> mailSenders,
            @Value("${spring.mail.host:}") String smtpHost,
            @Value("${tumsda.mail.from:}") String smtpFrom,
            @Value("${spring.mail.username:}") String smtpUsername,
            @Value("${tumsda.sms.provider:africastalking}") String smsProvider,
            @Value("${tumsda.sms.api-key:}") String smsApiKey,
            @Value("${tumsda.sms.username:}") String smsUsername,
            @Value("${tumsda.sms.sender-id:}") String smsSenderId,
            @Value("${tumsda.sms.twilio-sid:}") String twilioSid) {
        this.jdbcTemplate = jdbcTemplate;
        this.mailSenders = mailSenders;
        this.smtpHost = smtpHost == null ? "" : smtpHost.trim();
        this.smtpFrom = smtpFrom == null ? "" : smtpFrom.trim();
        this.smtpUsername = smtpUsername == null ? "" : smtpUsername.trim();
        this.smsProvider = smsProvider == null ? "africastalking" : smsProvider.trim().toLowerCase(Locale.ROOT);
        this.smsApiKey = smsApiKey == null ? "" : smsApiKey.trim();
        this.smsUsername = smsUsername == null ? "" : smsUsername.trim();
        this.smsSenderId = smsSenderId == null ? "" : smsSenderId.trim();
        this.twilioSid = twilioSid == null ? "" : twilioSid.trim();
    }

    public ChannelStatus status() {
        boolean smtpReady = !smtpHost.isBlank() && mailSenders.getIfAvailable() != null;
        boolean smsReady = !smsApiKey.isBlank() && ("twilio".equals(smsProvider) ? !twilioSid.isBlank() : !smsUsername.isBlank());
        String from = !smtpFrom.isBlank() ? smtpFrom : smtpUsername;
        return new ChannelStatus(smtpReady, smsReady, smsProvider, from);
    }

    public List<CommunicationLog> logs(AppPrincipal principal) {
        return jdbcTemplate.query("""
                SELECT l.id, l.channel, l.subject, l.body, l.recipient_count, l.status,
                       COALESCE(u.display_name, 'System') AS sent_by_name, l.created_at
                FROM communication_logs l
                LEFT JOIN app_users u ON u.church_id = l.church_id AND u.id = l.sent_by_user_id
                WHERE l.church_id = ?
                ORDER BY l.created_at DESC
                LIMIT 100
                """, (rs, i) -> new CommunicationLog(
                rs.getString("id"),
                rs.getString("channel"),
                rs.getString("subject"),
                rs.getString("body"),
                rs.getInt("recipient_count"),
                rs.getString("status"),
                rs.getString("sent_by_name"),
                rs.getTimestamp("created_at").toInstant()
        ), principal.churchId());
    }

    public void sendSystemEmail(String to, String subject, String body) {
        JavaMailSender sender = mailSenders.getIfAvailable();
        if (smtpHost.isBlank() || sender == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "SMTP email is not configured on the server yet (set SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD).");
        }
        String from = !smtpFrom.isBlank() ? smtpFrom : smtpUsername;
        SimpleMailMessage msg = new SimpleMailMessage();
        if (!from.isBlank()) msg.setFrom(from);
        msg.setTo(to);
        msg.setSubject(subject);
        msg.setText(body);
        sender.send(msg);
    }

    @Transactional
    public SendResult send(AppPrincipal principal, SendRequest request, String remoteIp) {
        String channel = request.channel() == null ? "EMAIL" : request.channel().trim().toUpperCase(Locale.ROOT);
        if (!"EMAIL".equals(channel) && !"SMS".equals(channel)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Channel must be EMAIL or SMS");
        }
        String body = request.body() == null ? "" : request.body().trim();
        if (body.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Message body is required");
        }

        List<String> targets = resolveRecipients(principal.churchId(), channel, request.audience(), request.orgUnitId(), request.customRecipients());
        if (targets.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "EMAIL".equals(channel) ? "No recipients with valid email addresses found." : "No recipients with valid phone numbers found.");
        }

        int delivered = 0;
        String finalStatus;
        String detail;

        if ("EMAIL".equals(channel)) {
            String subject = (request.subject() == null || request.subject().isBlank())
                    ? "TUMSDA Church Update" : request.subject().trim();
            JavaMailSender sender = mailSenders.getIfAvailable();
            if (smtpHost.isBlank() || sender == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "SMTP email is not configured on the server yet (set SMTP_HOST, SMTP_PORT, SMTP_USERNAME, SMTP_PASSWORD).");
            }
            String from = !smtpFrom.isBlank() ? smtpFrom : smtpUsername;
            for (String email : targets) {
                SimpleMailMessage msg = new SimpleMailMessage();
                if (!from.isBlank()) msg.setFrom(from);
                msg.setTo(email);
                msg.setSubject(subject);
                msg.setText(body);
                sender.send(msg);
                delivered++;
            }
            finalStatus = "SENT";
            detail = "Sent " + delivered + " email" + (delivered == 1 ? "" : "s") + " via SMTP.";
            recordLog(principal, "EMAIL", subject, body, delivered, finalStatus, remoteIp);
            return new SendResult(channel, targets.size(), delivered, finalStatus, detail);
        } else {
            if (!status().smsConfigured()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "SMS gateway is not configured on the server yet (set SMS_PROVIDER, SMS_API_KEY, and SMS_USERNAME or TWILIO_ACCOUNT_SID).");
            }
            if ("twilio".equals(smsProvider)) {
                for (String phone : targets) {
                    sendTwilioSms(normalizePhone(phone), body);
                    delivered++;
                }
            } else {
                sendAfricasTalkingBulk(targets.stream().map(this::normalizePhone).toList(), body);
                delivered = targets.size();
            }
            finalStatus = "SENT";
            detail = "Sent " + delivered + " SMS message" + (delivered == 1 ? "" : "s") + " via " + smsProvider + ".";
            recordLog(principal, "SMS", null, body, delivered, finalStatus, remoteIp);
            return new SendResult(channel, targets.size(), delivered, finalStatus, detail);
        }
    }

    private void sendAfricasTalkingBulk(List<String> phones, String message) {
        String form = "username=" + enc(smsUsername)
                + "&to=" + enc(String.join(",", phones))
                + "&message=" + enc(message)
                + (smsSenderId.isBlank() ? "" : "&from=" + enc(smsSenderId));
        URI uri = URI.create("sandbox".equalsIgnoreCase(smsUsername)
                ? "https://api.sandbox.africastalking.com/version1/messaging"
                : "https://api.africastalking.com/version1/messaging");
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("apiKey", smsApiKey)
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "SMS gateway returned status " + res.statusCode());
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reach SMS gateway");
        }
    }

    private void sendTwilioSms(String toPhone, String message) {
        if (smsSenderId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Set SMS_SENDER_ID (Twilio phone number) to send SMS");
        }
        String form = "To=" + enc(toPhone) + "&From=" + enc(smsSenderId) + "&Body=" + enc(message);
        String auth = Base64.getEncoder().encodeToString((twilioSid + ":" + smsApiKey).getBytes(StandardCharsets.UTF_8));
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.twilio.com/2010-04-01/Accounts/" + twilioSid + "/Messages.json"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Basic " + auth)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Twilio SMS returned status " + res.statusCode());
            }
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not reach Twilio SMS gateway");
        }
    }

    private List<String> resolveRecipients(String churchId, String channel, String audience, String orgUnitId, List<String> custom) {
        String col = "EMAIL".equals(channel) ? "p.email" : "p.phone";
        Set<String> result = new LinkedHashSet<>();
        String mode = audience == null ? "ALL_MEMBERS" : audience.trim().toUpperCase(Locale.ROOT);
        if ("CUSTOM".equals(mode) && custom != null) {
            for (String item : custom) {
                if (item != null && !item.isBlank()) result.add(item.trim());
            }
            return new ArrayList<>(result);
        }
        if ("MINISTRY".equals(mode) && orgUnitId != null && !orgUnitId.isBlank()) {
            List<String> rows = jdbcTemplate.query("""
                    SELECT DISTINCT """ + col + """
                    FROM ministry_members mm
                    JOIN people p ON p.church_id = mm.church_id AND p.id = mm.person_id
                    WHERE mm.church_id = ? AND mm.ministry_id = ? AND p.active = TRUE AND """ + col + " IS NOT NULL AND TRIM(" + col + ") <> ''",
                    (rs, i) -> rs.getString(1), churchId, orgUnitId.trim());
            result.addAll(rows);
            return new ArrayList<>(result);
        }
        List<String> rows = jdbcTemplate.query("""
                SELECT """ + col + " FROM people p WHERE p.church_id = ? AND p.active = TRUE AND " + col + " IS NOT NULL AND TRIM(" + col + ") <> '' LIMIT 500",
                (rs, i) -> rs.getString(1), churchId);
        result.addAll(rows);
        return new ArrayList<>(result);
    }

    private String normalizePhone(String phone) {
        String digits = phone.replaceAll("[^0-9+]", "");
        if (digits.startsWith("0") && digits.length() == 10) {
            return "+254" + digits.substring(1);
        }
        if (digits.startsWith("254") && digits.length() == 12) {
            return "+" + digits;
        }
        return digits;
    }

    private void recordLog(AppPrincipal principal, String channel, String subject, String body, int count, String status, String remoteIp) {
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO communication_logs (id, church_id, channel, subject, body, recipient_count, status, sent_by_user_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, id, principal.churchId(), channel, subject, body, count, status, principal.id());
        jdbcTemplate.update("""
                INSERT INTO audit_logs (church_id, actor_user_id, action, entity_type, entity_id, remote_ip)
                VALUES (?, ?, 'COMMUNICATION_SENT', 'COMMUNICATION', ?, ?)
                """, principal.churchId(), principal.id(), id, remoteIp);
    }

    private String enc(String v) {
        return URLEncoder.encode(v == null ? "" : v, StandardCharsets.UTF_8);
    }

    public record ChannelStatus(boolean smtpConfigured, boolean smsConfigured, String smsProvider, String fromAddress) { }
    public record SendRequest(String channel, String audience, String orgUnitId, String subject, String body, List<String> customRecipients) { }
    public record SendResult(String channel, int recipientCount, int deliveredCount, String status, String detail) { }
    public record CommunicationLog(String id, String channel, String subject, String body, int recipientCount, String status, String sentByName, Instant createdAt) { }
}
