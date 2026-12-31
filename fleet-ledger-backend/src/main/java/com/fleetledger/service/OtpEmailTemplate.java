package com.fleetledger.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class OtpEmailTemplate {

    private static final ZoneId IST_ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter STATUS_TIME_FORMAT =
            DateTimeFormatter.ofPattern("h:mm", Locale.US);

    private OtpEmailTemplate() {}

    public static void sendOtpEmail(
            JavaMailSender mailSender,
            String fromAddress,
            String toAddress,
            String code,
            int expiryMinutes) {
        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(fromAddress);
            helper.setTo(toAddress);
            helper.setSubject(code + " is your Fleet Ledger verification code");

            String safeCode = escapeHtml(code == null ? "" : code.trim());
            char[] chars = safeCode.toCharArray();

            String formattedTime = ZonedDateTime.now(IST_ZONE).format(STATUS_TIME_FORMAT);

            String plainText = "Fleet Ledger — Account Verification\n\n"
                    + "Your one-time verification code is: " + safeCode + "\n"
                    + "This code expires in " + expiryMinutes + " minutes.\n\n"
                    + "If you did not request this OTP, you can safely ignore this email.\n\n"
                    + "© 2026 Fleet Ledger. All rights reserved.";

            String[] borderColors = {"#38bdf8", "#a855f7", "#f43f5e", "#f59e0b", "#34d399", "#38bdf8"};

            StringBuilder digitCells = new StringBuilder();
            StringBuilder mirrorCells = new StringBuilder();

            for (int i = 0; i < chars.length; i++) {
                String delay = String.format(Locale.US, "%.1fs", -i * 0.6);
                String borderColor = borderColors[i % borderColors.length];
                char ch = chars[i];

                digitCells.append("""
                        <td align="center" valign="middle" style="padding:0 3px;">
                          <table role="presentation" cellspacing="0" cellpadding="0" border="0" style="border-collapse:separate;">
                            <tr>
                              <td align="center" valign="middle" width="42" height="54" bgcolor="#11192d" class="digit-tile" style="width:42px;height:54px;background-color:#11192d;background-image:linear-gradient(180deg,rgba(255,255,255,0.14) 0%%,rgba(15,23,42,0.94) 100%%);border:2px solid %s;border-radius:12px;text-align:center;vertical-align:middle;font-family:'Space Grotesk','Plus Jakarta Sans',-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;font-size:26px;font-weight:700;color:#ffffff;line-height:54px;animation-delay:%s;">%s</td>
                            </tr>
                          </table>
                        </td>
                        """.formatted(borderColor, delay, ch));

                mirrorCells.append("""
                        <td align="center" valign="top" width="42" style="width:42px;padding:0 3px;text-align:center;font-family:'Space Grotesk','Plus Jakarta Sans',-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;font-size:22px;font-weight:700;line-height:20px;color:#334155;">%s</td>
                        """.formatted(ch));
            }

            String html = """
                    <!DOCTYPE html>
                    <html lang="en">
                    <head>
                      <meta charset="UTF-8">
                      <meta name="viewport" content="width=device-width, initial-scale=1.0">
                      <meta name="color-scheme" content="dark">
                      <meta name="supported-color-schemes" content="dark">
                      <title>Fleet Ledger Verification Code</title>
                      <style>
                        @import url('https://fonts.googleapis.com/css2?family=Plus+Jakarta+Sans:wght@400;500;600;700;800&family=Space+Grotesk:wght@600;700&display=swap');

                        html, body {
                          margin: 0 !important;
                          padding: 0 !important;
                          width: 100%% !important;
                          background-color: #03050a !important;
                          color: #f8fafc !important;
                        }
                        @keyframes digitBorderBlink {
                          0%%   { border-color: #38bdf8; box-shadow: 0 0 14px rgba(56,189,248,0.65); }
                          22%%  { border-color: #a855f7; box-shadow: 0 0 14px rgba(168,85,247,0.65); }
                          44%%  { border-color: #f43f5e; box-shadow: 0 0 14px rgba(244,63,94,0.60); }
                          66%%  { border-color: #f59e0b; box-shadow: 0 0 14px rgba(245,158,11,0.60); }
                          82%%  { border-color: #34d399; box-shadow: 0 0 14px rgba(52,211,153,0.55); }
                          91%%  { border-color: #334155; box-shadow: none; }
                          100%% { border-color: #38bdf8; box-shadow: 0 0 14px rgba(56,189,248,0.65); }
                        }
                        .digit-tile {
                          animation: digitBorderBlink 3.6s ease-in-out infinite;
                        }
                        @media only screen and (max-width: 480px) {
                          .outer-pad { padding: 16px 8px !important; }
                          .digit-tile { width: 36px !important; height: 48px !important; line-height: 48px !important; font-size: 22px !important; }
                        }
                      </style>
                    </head>
                    <body bgcolor="#03050a" style="margin:0;padding:0;width:100%%;background-color:#03050a;font-family:'Plus Jakarta Sans',-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Arial,sans-serif;color:#f8fafc;">

                      <!-- Full-Width Dark Aurora Canvas -->
                      <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" bgcolor="#03050a" style="width:100%%;border-collapse:collapse;background-color:#03050a;background-image:radial-gradient(ellipse 70%% 55%% at 18%% 12%%,rgba(56,189,248,0.24) 0%%,transparent 60%%),radial-gradient(ellipse 65%% 55%% at 82%% 18%%,rgba(168,85,247,0.25) 0%%,transparent 58%%),radial-gradient(ellipse 60%% 50%% at 50%% 95%%,rgba(244,63,94,0.16) 0%%,transparent 62%%);">
                        <tr>
                          <td class="outer-pad" align="center" valign="top" style="padding:36px 12px;">

                            <!-- Centered Flat iPhone 18 Pro Titanium Bezel -->
                            <table role="presentation" width="396" cellspacing="0" cellpadding="0" border="0" align="center" bgcolor="#1c202a" style="width:100%%;max-width:396px;margin:0 auto;border-collapse:separate;background-color:#1c202a;background-image:linear-gradient(145deg,#3c4252 0%%,#1c202a 24%%,#0f1218 50%%,#2d3342 78%%,#181c26 100%%);border-radius:48px;border:1px solid #475569;">
                              <tr>
                                <td style="padding:11px;">

                                  <!-- Inner Phone Screen -->
                                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" bgcolor="#090d18" style="width:100%%;border-collapse:separate;background-color:#090d18;background-image:radial-gradient(ellipse 90%% 45%% at 15%% 0%%,rgba(56,189,248,0.22) 0%%,transparent 60%%),radial-gradient(ellipse 80%% 45%% at 88%% 8%%,rgba(168,85,247,0.20) 0%%,transparent 60%%);border-radius:38px;border:1px solid #1e293b;overflow:hidden;">

                                    <!-- Status Bar & Dynamic Island -->
                                    <tr>
                                      <td align="center" style="padding:14px 22px 10px;">
                                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                                          <tr>
                                            <td width="60" align="left" valign="middle" style="font-size:12px;font-weight:700;color:#f8fafc;">%s</td>
                                            <td align="center" valign="middle">
                                              <table role="presentation" cellspacing="0" cellpadding="0" border="0" align="center" bgcolor="#000000" style="background-color:#000000;border-radius:999px;border:1px solid #1e293b;">
                                                <tr>
                                                  <td width="98" height="24" align="right" valign="middle" style="width:98px;height:24px;padding-right:10px;font-size:9px;color:#3b82f6;">&#9679;</td>
                                                </tr>
                                              </table>
                                            </td>
                                            <td width="60" align="right" valign="middle" style="font-size:10px;color:#f8fafc;letter-spacing:1px;">&#9679;&#9679;&#9679;</td>
                                          </tr>
                                        </table>
                                      </td>
                                    </tr>

                                    <!-- Email Card Inside Phone -->
                                    <tr>
                                      <td align="center" style="padding:4px 12px 12px;">
                                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" bgcolor="#0c1220" style="width:100%%;border-collapse:separate;background-color:#0c1220;border-radius:24px;border:1px solid #263147;overflow:hidden;">

                                          <!-- Top Rainbow Accent Bar -->
                                          <tr>
                                            <td bgcolor="#38bdf8" style="height:4px;line-height:4px;font-size:0;background-image:linear-gradient(90deg,#38bdf8 0%%,#a855f7 35%%,#f43f5e 68%%,#f59e0b 100%%);">&nbsp;</td>
                                          </tr>

                                          <!-- Header -->
                                          <tr>
                                            <td bgcolor="#0e1526" style="padding:18px 20px 16px;border-bottom:1px solid #1e293b;background-color:#0e1526;">
                                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0">
                                                <tr>
                                                  <td align="left" valign="middle">
                                                    <div style="font-size:18px;font-weight:800;letter-spacing:-0.3px;color:#ffffff;">Fleet <span style="color:#38bdf8;">Ledger</span></div>
                                                    <div style="font-size:10px;font-weight:600;letter-spacing:1.2px;text-transform:uppercase;color:#94a3b8;margin-top:2px;">Security &amp; Verification</div>
                                                  </td>
                                                  <td align="right" valign="middle">
                                                    <span style="display:inline-block;padding:5px 10px;border-radius:999px;background-color:#0f2942;border:1px solid #38bdf8;font-size:10px;font-weight:700;color:#7dd3fc;letter-spacing:0.5px;">&#9679; %d MIN OTP</span>
                                                  </td>
                                                </tr>
                                              </table>
                                            </td>
                                          </tr>

                                          <!-- Body -->
                                          <tr>
                                            <td bgcolor="#0c1220" style="padding:22px 18px 20px;background-color:#0c1220;">
                                              <div style="font-size:21px;font-weight:700;letter-spacing:-0.3px;color:#ffffff;margin-bottom:8px;">Confirm your login</div>
                                              <div style="font-size:13px;line-height:20px;color:#cbd5e1;margin-bottom:20px;">
                                                Use this one-time verification code to complete your Fleet Ledger sign-in. Never share it with anyone.
                                              </div>

                                              <!-- OTP Stage -->
                                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" bgcolor="#090e1a" style="width:100%%;border-collapse:separate;background-color:#090e1a;border-radius:20px;border:1px solid #263147;">
                                                <tr>
                                                  <td align="center" style="padding:18px 8px 16px;">
                                                    <div style="font-size:10px;font-weight:700;letter-spacing:1.8px;text-transform:uppercase;color:#bae6fd;margin-bottom:14px;">One-Time Passcode</div>

                                                    <!-- Centered Individual Digit Tiles -->
                                                    <table role="presentation" cellspacing="0" cellpadding="0" border="0" align="center" style="margin:0 auto;">
                                                      <tr>
                                                        %s
                                                      </tr>
                                                    </table>

                                                    <!-- Clean Faded Reflection Row -->
                                                    <table role="presentation" cellspacing="0" cellpadding="0" border="0" align="center" style="margin:4px auto 0;">
                                                      <tr>
                                                        %s
                                                      </tr>
                                                    </table>

                                                    <!-- OTP Copy Pill (Email-Safe) -->
                                                    <table role="presentation" cellspacing="0" cellpadding="0" border="0" align="center" style="margin:14px auto 0;">
                                                      <tr>
                                                        <td align="center" bgcolor="#151f36" style="padding:8px 18px;border-radius:999px;background-color:#151f36;border:1px solid #334155;font-size:12px;font-weight:600;color:#f8fafc;letter-spacing:1px;">
                                                          OTP: %s
                                                        </td>
                                                      </tr>
                                                    </table>
                                                  </td>
                                                </tr>
                                              </table>

                                              <!-- Expiry Notice -->
                                              <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" border="0" bgcolor="#261b12" style="width:100%%;margin-top:16px;border-collapse:separate;background-color:#261b12;border-radius:14px;border:1px solid #b45309;">
                                                <tr>
                                                  <td style="padding:11px 14px;font-size:12px;line-height:18px;color:#fef3c7;">
                                                    <strong style="color:#fbbf24;">Expires in %d minutes.</strong> Complete verification within %d minutes or request a fresh code.
                                                  </td>
                                                </tr>
                                              </table>

                                              <div style="margin-top:14px;font-size:11.5px;line-height:18px;color:#94a3b8;">
                                                Didn&rsquo;t request this email? You can safely ignore it &mdash; no changes were made to your account.
                                              </div>
                                            </td>
                                          </tr>

                                          <!-- Industry-Standard Footer -->
                                          <tr>
                                            <td align="center" bgcolor="#070b14" style="padding:16px 18px 18px;background-color:#070b14;border-top:1px solid #1e293b;">
                                              <div style="font-size:11.5px;font-weight:700;color:#e2e8f0;margin-bottom:4px;">Fleet Ledger Technologies</div>
                                              <div style="font-size:10.5px;line-height:16px;color:#94a3b8;">
                                                Automated security notification &bull; Do not reply.<br>
                                                <a href="https://fleetledger.in/privacy" style="color:#7dd3fc;text-decoration:none;">Privacy Policy</a>
                                                &nbsp;&middot;&nbsp;
                                                <a href="https://fleetledger.in/terms" style="color:#7dd3fc;text-decoration:none;">Terms of Service</a>
                                                &nbsp;&middot;&nbsp;
                                                <a href="https://fleetledger.in/security" style="color:#7dd3fc;text-decoration:none;">Security</a>
                                              </div>
                                              <div style="font-size:10.5px;color:#64748b;margin-top:6px;">&copy; 2026 Fleet Ledger. All rights reserved.</div>
                                            </td>
                                          </tr>

                                        </table>
                                      </td>
                                    </tr>

                                    <!-- iOS Home Indicator -->
                                    <tr>
                                      <td align="center" style="padding:2px 0 12px;">
                                        <table role="presentation" cellspacing="0" cellpadding="0" border="0" align="center" bgcolor="#cbd5e1" style="background-color:#cbd5e1;border-radius:999px;">
                                          <tr>
                                            <td width="126" height="4" style="width:126px;height:4px;font-size:0;line-height:0;">&nbsp;</td>
                                          </tr>
                                        </table>
                                      </td>
                                    </tr>

                                  </table>
                                </td>
                              </tr>
                            </table>

                          </td>
                        </tr>
                      </table>
                    </body>
                    </html>
                    """.formatted(
                    formattedTime,
                    expiryMinutes,
                    digitCells.toString(),
                    mirrorCells.toString(),
                    safeCode,
                    expiryMinutes,
                    expiryMinutes
            );

            helper.setText(plainText, html);
            mailSender.send(mimeMessage);
        } catch (MessagingException e) {
            throw new IllegalStateException("Failed to build OTP email", e);
        }
    }

    private static String escapeHtml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}