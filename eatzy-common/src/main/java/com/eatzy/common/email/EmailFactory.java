package com.eatzy.common.email;

/**
 * Factory Pattern: Centralized factory for creating all email content.
 *
 * Purpose: Eliminate DRY violation — all HTML email templates are defined
 * ONCE here and reused by any service that needs to send email.
 *
 * Usage:
 *   Email email = EmailFactory.createOtpEmail(to, userName, otp);
 *   emailSenderService.send(email);
 *
 * Each service has its own JavaMailSender (no coupling), but shares
 * the same templates via this factory from eatzy-common.
 */
public class EmailFactory {

    private EmailFactory() {
        // Static utility class — do not instantiate
    }

    // =====================================================================
    // OTP / Verification Email
    // =====================================================================

    /**
     * Creates an OTP verification email.
     *
     * @param to       Recipient email address
     * @param userName Recipient's display name
     * @param otpCode  6-digit OTP code
     * @return Email object ready to be sent
     */
    public static Email createOtpEmail(String to, String userName, String otpCode) {
        String htmlBody = String.format("""
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <style>
                        body { font-family: Arial, sans-serif; line-height: 1.6; color: #333; }
                        .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                        .header { background: linear-gradient(135deg, #667eea 0%%, #764ba2 100%%); color: white; padding: 30px; text-align: center; border-radius: 10px 10px 0 0; }
                        .content { background: #f9f9f9; padding: 30px; border-radius: 0 0 10px 10px; }
                        .otp-box { background: white; border: 2px dashed #667eea; border-radius: 10px; padding: 20px; margin: 30px 0; text-align: center; }
                        .otp-code { font-size: 36px; font-weight: bold; letter-spacing: 10px; color: #667eea; font-family: 'Courier New', monospace; }
                        .footer { text-align: center; margin-top: 20px; color: #666; font-size: 12px; }
                        .warning { background: #fff3cd; border-left: 4px solid #ffc107; padding: 15px; margin: 20px 0; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="header">
                            <h1>🍔 Eatzy</h1>
                            <p>Verify your account</p>
                        </div>
                        <div class="content">
                            <h2>Hi %s!</h2>
                            <p>Thank you for signing up with Eatzy.</p>
                            <p>Enter this code to finish signing up:</p>
                            <div class="otp-box">
                                <p style="margin: 0; font-size: 14px; color: #666;">Your code</p>
                                <div class="otp-code">%s</div>
                            </div>
                            <div class="warning">
                                <strong>⏰ Please note:</strong> This code works for <strong>15 minutes</strong>.
                            </div>
                            <p>If you did not create this account, you can ignore this email.</p>
                            <hr style="border: none; border-top: 1px solid #ddd; margin: 30px 0;">
                            <p>This email was sent to <strong>%s</strong> because this address was used to sign up with Eatzy.</p>
                        </div>
                        <div class="footer">
                            <p>© 2025 Eatzy. All rights reserved.</p>
                            <p>This email was sent automatically. Please do not reply.</p>
                        </div>
                    </div>
                </body>
                </html>
                """, escape(userName), otpCode, to);

        return Email.builder()
                .to(to)
                .subject("Verify your Eatzy account")
                .htmlBody(htmlBody)
                .build();
    }

    // =====================================================================
    // Password Reset Email
    // =====================================================================

    /**
     * Creates the email with the code for a new password.
     *
     * @param to       Recipient email address
     * @param userName Recipient's display name
     * @param code     6-digit code
     * @return Email object ready to be sent
     */
    public static Email createPasswordResetEmail(String to, String userName, String code) {
        String htmlBody = String.format("""
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <style>
                        body { font-family: Arial, sans-serif; line-height: 1.6; color: #333; }
                        .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                        .header { background: #1a1a1a; color: white; padding: 30px; text-align: center; border-radius: 10px 10px 0 0; }
                        .content { background: #f9f9f9; padding: 30px; border-radius: 0 0 10px 10px; }
                        .otp-box { background: white; border: 2px dashed #78c841; border-radius: 10px; padding: 20px; margin: 30px 0; text-align: center; }
                        .otp-code { font-size: 36px; font-weight: bold; letter-spacing: 10px; color: #1a1a1a; font-family: 'Courier New', monospace; }
                        .footer { text-align: center; margin-top: 20px; color: #666; font-size: 12px; }
                        .warning { background: #fff3cd; border-left: 4px solid #ffc107; padding: 15px; margin: 20px 0; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="header">
                            <h1>🍔 Eatzy</h1>
                            <p>Reset your password</p>
                        </div>
                        <div class="content">
                            <h2>Hi %s!</h2>
                            <p>You asked to reset the password of your Eatzy account. Enter this code to choose a new one:</p>
                            <div class="otp-box">
                                <p style="margin: 0; font-size: 14px; color: #666;">Your code</p>
                                <div class="otp-code">%s</div>
                            </div>
                            <div class="warning">
                                <strong>⏰ Please note:</strong> This code works for <strong>15 minutes</strong>. Do not give it to anyone, not even to someone who says they work for Eatzy.
                            </div>
                            <p>If you did not ask for it, you can ignore this email. Your password stays the same.</p>
                        </div>
                        <div class="footer">
                            <p>This email was sent automatically. Please do not reply.</p>
                        </div>
                    </div>
                </body>
                </html>
                """, escape(userName), code);

        return Email.builder()
                .to(to)
                .subject("Your code for a new Eatzy password")
                .htmlBody(htmlBody)
                .build();
    }

    /** People choose their own names, so a name must not be able to add markup to a mail. */
    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    // =====================================================================
    // Welcome Email
    // =====================================================================

    /**
     * Creates a welcome email sent after successful email verification.
     *
     * @param to       Recipient email address
     * @param userName Recipient's display name
     * @return Email object ready to be sent
     */
    public static Email createWelcomeEmail(String to, String userName) {
        String htmlBody = String.format("""
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <style>
                        body { font-family: Arial, sans-serif; line-height: 1.6; color: #333; }
                        .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                        .header { background: linear-gradient(135deg, #667eea 0%%, #764ba2 100%%); color: white; padding: 30px; text-align: center; border-radius: 10px 10px 0 0; }
                        .content { background: #f9f9f9; padding: 30px; border-radius: 0 0 10px 10px; }
                        .feature { display: inline-block; width: 30%%; text-align: center; margin: 10px; }
                        .feature-icon { font-size: 40px; }
                        .footer { text-align: center; margin-top: 20px; color: #666; font-size: 12px; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="header">
                            <h1>🎉 Welcome!</h1>
                        </div>
                        <div class="content">
                            <h2>Hi %s!</h2>
                            <p>Your account is verified! 🎊</p>
                            <p>You can now use everything Eatzy has:</p>
                            <div style="text-align: center; margin: 30px 0;">
                                <div class="feature">
                                    <div class="feature-icon">🍕</div>
                                    <p>Order from hundreds of stores</p>
                                </div>
                                <div class="feature">
                                    <div class="feature-icon">⚡</div>
                                    <p>Fast delivery</p>
                                </div>
                                <div class="feature">
                                    <div class="feature-icon">💳</div>
                                    <p>Easy payment</p>
                                </div>
                            </div>
                            <p>We hope you enjoy it!</p>
                        </div>
                        <div class="footer">
                            <p>© 2025 Eatzy. All rights reserved.</p>
                        </div>
                    </div>
                </body>
                </html>
                """, escape(userName));

        return Email.builder()
                .to(to)
                .subject("Welcome to Eatzy! 🎉")
                .htmlBody(htmlBody)
                .build();
    }

    // =====================================================================
    // Restaurant Approved Email
    // =====================================================================

    /**
     * Creates a notification email sent to a restaurant owner when their
     * restaurant is approved by admin.
     *
     * @param to             Owner's email address
     * @param restaurantName Name of the approved restaurant
     * @return Email object ready to be sent
     */
    public static Email createRestaurantApprovedEmail(String to, String restaurantName) {
        String htmlBody = String.format("""
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <style>
                        body { font-family: Arial, sans-serif; line-height: 1.6; color: #333; }
                        .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                        .header { background: linear-gradient(135deg, #11998e 0%%, #38ef7d 100%%); color: white; padding: 30px; text-align: center; border-radius: 10px 10px 0 0; }
                        .content { background: #f9f9f9; padding: 30px; border-radius: 0 0 10px 10px; }
                        .badge { background: #e8f5e9; border-left: 4px solid #4caf50; padding: 15px; margin: 20px 0; border-radius: 0 8px 8px 0; }
                        .cta { text-align: center; margin: 30px 0; }
                        .footer { text-align: center; margin-top: 20px; color: #666; font-size: 12px; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="header">
                            <h1>🎊 Congratulations!</h1>
                            <p>Your store is approved</p>
                        </div>
                        <div class="content">
                            <div class="badge">
                                <strong>✅ Your store "%s" is approved!</strong>
                            </div>
                            <p>Hello,</p>
                            <p>We are happy to tell you that the Eatzy team has checked
                            and approved your store <strong>%s</strong>.</p>
                            <p>From now on customers can find your store on Eatzy,
                            and you can take orders right away.</p>
                            <div class="cta">
                                <p>🍽️ Log in and start with your menu!</p>
                            </div>
                            <p>If you have any questions, please contact our support team.</p>
                        </div>
                        <div class="footer">
                            <p>© 2025 Eatzy. All rights reserved.</p>
                            <p>This email was sent automatically. Please do not reply.</p>
                        </div>
                    </div>
                </body>
                </html>
                """, escape(restaurantName), escape(restaurantName));

        return Email.builder()
                .to(to)
                .subject("🎊 " + restaurantName + " is approved on Eatzy!")
                .htmlBody(htmlBody)
                .build();
    }

    /** Tells the owner why their store was refused, and that they can apply again. */
    public static Email createRestaurantRejectedEmail(String to, String restaurantName, String reason) {
        String htmlBody = String.format("""
                <!DOCTYPE html>
                <html>
                <head>
                    <meta charset="UTF-8">
                    <style>
                        body { font-family: Arial, sans-serif; line-height: 1.6; color: #333; }
                        .container { max-width: 600px; margin: 0 auto; padding: 20px; }
                        .header { background: #1a1a1a; color: white; padding: 30px; text-align: center; border-radius: 10px 10px 0 0; }
                        .content { background: #f9f9f9; padding: 30px; border-radius: 0 0 10px 10px; }
                        .reason { background: #fff7ed; border-left: 4px solid #f97316; padding: 15px; margin: 20px 0; border-radius: 0 8px 8px 0; }
                        .footer { text-align: center; margin-top: 20px; color: #666; font-size: 12px; }
                    </style>
                </head>
                <body>
                    <div class="container">
                        <div class="header"><h1>Almost there</h1></div>
                        <div class="content">
                            <p>Hello,</p>
                            <p>We have looked at your store <strong>%s</strong> and cannot approve it yet:</p>
                            <div class="reason">%s</div>
                            <p>Please log in to the Eatzy app for restaurants, change what is needed and send it again.</p>
                        </div>
                        <div class="footer"><p>This email was sent automatically. Please do not reply.</p></div>
                    </div>
                </body>
                </html>
                """, escape(restaurantName), escape(reason));
        return Email.builder()
                .to(to)
                .subject("Your store on Eatzy needs a change")
                .htmlBody(htmlBody)
                .build();
    }
}
