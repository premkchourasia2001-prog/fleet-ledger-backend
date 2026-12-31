package com.fleetledger.service;

import com.fleetledger.model.OtpChannel;
import com.fleetledger.model.PlatformSettings;
import com.fleetledger.repository.PlatformSettingsRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class OtpService {

    private static final long SETTINGS_ROW_ID = 1L;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final PlatformSettingsRepository settingsRepository;
    private final JavaMailSender mailSender;
    private final RestClient smsClient;

    private final String mailFrom;
    private final boolean smsEnabled;
    private final String smsProviderUrl;
    private final String smsApiKey;
    private final String smsSenderId;
    private final String smsTemplateId;

    private final Map<String, OtpEntry> otpStore = new ConcurrentHashMap<>();

    private record OtpEntry(String codeHash, Instant expiresAt) {}

    public OtpService(
            PlatformSettingsRepository settingsRepository,
            JavaMailSender mailSender,
            @Value("${app.otp.mail-from:noreply@fleetledger.in}") String mailFrom,
            @Value("${app.otp.sms.enabled:false}") boolean smsEnabled,
            @Value("${app.otp.sms.provider-url:}") String smsProviderUrl,
            @Value("${app.otp.sms.api-key:}") String smsApiKey,
            @Value("${app.otp.sms.sender-id:FLTLDG}") String smsSenderId,
            @Value("${app.otp.sms.template-id:}") String smsTemplateId) {
        this.settingsRepository = settingsRepository;
        this.mailSender = mailSender;
        this.smsClient = RestClient.create();
        this.mailFrom = mailFrom;
        this.smsEnabled = smsEnabled;
        this.smsProviderUrl = smsProviderUrl;
        this.smsApiKey = smsApiKey;
        this.smsSenderId = smsSenderId;
        this.smsTemplateId = smsTemplateId;
    }

    public PlatformSettings getSettings() {
        return settingsRepository.findById(SETTINGS_ROW_ID)
                .orElseGet(() -> settingsRepository.save(
                        PlatformSettings.builder()
                                .id(SETTINGS_ROW_ID)
                                .otpChannel(OtpChannel.EMAIL)
                                .otpExpiryMinutes(5)
                                .maxResendPerHour(5)
                                .build()
                ));
    }

    public PlatformSettings updateSettings(OtpChannel channel, int expiryMinutes, int maxResendPerHour) {
        PlatformSettings settings = getSettings();
        if (channel != null) {
            settings.setOtpChannel(channel);
        }
        if (expiryMinutes >= 1 && expiryMinutes <= 30) {
            settings.setOtpExpiryMinutes(expiryMinutes);
        }
        if (maxResendPerHour >= 1 && maxResendPerHour <= 20) {
            settings.setMaxResendPerHour(maxResendPerHour);
        }
        return settingsRepository.save(settings);
    }

    public String sendOtp(String identifierKey, String email, String phone) {
        PlatformSettings settings = getSettings();
        String code = String.valueOf(100_000 + RANDOM.nextInt(900_000));
        Instant expiresAt = Instant.now().plus(settings.getOtpExpiryMinutes(), ChronoUnit.MINUTES);
        otpStore.put(identifierKey, new OtpEntry(sha256(identifierKey + ":" + code), expiresAt));

        OtpChannel channel = settings.getOtpChannel();
        boolean sentAny = false;

        if ((channel == OtpChannel.EMAIL || channel == OtpChannel.BOTH) && email != null && !email.isBlank()) {
            sendEmailOtp(email.trim(), code, settings.getOtpExpiryMinutes());
            sentAny = true;
        }
        if ((channel == OtpChannel.SMS || channel == OtpChannel.BOTH) && phone != null && !phone.isBlank()) {
            sendSmsOtp(normalizePhone(phone), code, settings.getOtpExpiryMinutes());
            sentAny = true;
        }
        if (!sentAny) {
            otpStore.remove(identifierKey);
            throw new IllegalArgumentException("No valid email or phone provided for OTP channel " + channel);
        }
        return channel.name();
    }

    public boolean verifyOtp(String identifierKey, String code) {
        OtpEntry entry = otpStore.get(identifierKey);
        if (entry == null || Instant.now().isAfter(entry.expiresAt())) {
            otpStore.remove(identifierKey);
            return false;
        }
        String candidateHash = sha256(identifierKey + ":" + (code != null ? code.trim() : ""));
        boolean match = MessageDigest.isEqual(
                entry.codeHash().getBytes(StandardCharsets.UTF_8),
                candidateHash.getBytes(StandardCharsets.UTF_8)
        );
        if (match) {
            otpStore.remove(identifierKey);
        }
        return match;
    }

    private void sendEmailOtp(String email, String code, int expiryMinutes) {
        if (mailSender == null) {
            throw new IllegalStateException("JavaMailSender is not configured");
        }
        String from = (mailFrom != null && !mailFrom.isBlank())
                ? mailFrom.trim()
                : "noreply@fleetledger.in";

        OtpEmailTemplate.sendOtpEmail(mailSender, from, email, code, expiryMinutes);
        log.info("Dispatched HTML OTP email to {}", email);
    }

    private void sendSmsOtp(String phone, String code, int expiryMinutes) {
        if (!smsEnabled || smsProviderUrl == null || smsProviderUrl.isBlank() || smsApiKey == null || smsApiKey.isBlank()) {
            throw new IllegalStateException("SMS OTP provider is not configured (set OTP_SMS_ENABLED=true, OTP_SMS_URL, OTP_SMS_API_KEY)");
        }
        Map<String, Object> payload = Map.of(
                "mobiles", phone,
                "sender", smsSenderId,
                "template_id", smsTemplateId,
                "otp", code,
                "expiryMinutes", expiryMinutes
        );
        smsClient.post()
                .uri(smsProviderUrl)
                .header("authkey", smsApiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
        log.info("Dispatched OTP SMS to {}", phone);
    }

    private static String normalizePhone(String phone) {
        String digits = phone.replaceAll("\\D+", "");
        if (digits.length() == 10) {
            return "91" + digits;
        }
        return digits;
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}