package com.palmclaw.channels

data class EmailAccountConfig(
    val consentGranted: Boolean,
    val imapHost: String,
    val imapPort: Int,
    val imapUsername: String,
    val imapPassword: String,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpUsername: String,
    val smtpPassword: String,
    val fromAddress: String,
    val autoReplyEnabled: Boolean = true,
    val pollIntervalSeconds: Long = 15L,
    val maxBodyChars: Int = 12_000
)
