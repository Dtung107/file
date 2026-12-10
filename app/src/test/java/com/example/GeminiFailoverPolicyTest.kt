package com.example

import com.example.filemanager.ai.AppCheckProviderMode
import com.example.filemanager.ai.GeminiFailoverPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiFailoverPolicyTest {

    @Test
    fun `transient HTTP statuses trigger fallback`() {
        assertTrue(GeminiFailoverPolicy.isTransientServerMessage("HTTP 429: Too Many Requests"))
        assertTrue(GeminiFailoverPolicy.isTransientServerMessage("Service 503 unavailable"))
        assertTrue(GeminiFailoverPolicy.isTransientServerMessage("Gateway timeout 504"))
        assertTrue(GeminiFailoverPolicy.isTransientServerMessage("Model is currently overloaded due to high demand"))
        assertTrue(GeminiFailoverPolicy.isTransientServerMessage("RESOURCE_EXHAUSTED quota hit"))
    }

    @Test
    fun `non-transient client or app check failures do not trigger fallback`() {
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage("HTTP 400 Invalid thinking budget"))
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage("401 Unauthorized API request"))
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage("403 Forbidden"))
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage("App Check token validation failed (503)"))
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage(""))
        assertFalse(GeminiFailoverPolicy.isTransientServerMessage(null))
    }

    @Test
    fun `app check failure preserves authentic server message and appends provider diagnostics`() {
        val formatted = GeminiFailoverPolicy.formatUserFacingError(
            "Firebase App Check token is invalid.",
            AppCheckProviderMode.RECAPTCHA_ENTERPRISE
        )
        assertTrue(formatted.contains("Firebase App Check token is invalid."))
        assertTrue(formatted.contains("RECAPTCHA_ENTERPRISE"))
    }
}
