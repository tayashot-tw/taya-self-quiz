package com.examlens.app

import com.examlens.app.data.model.AiProvider
import com.examlens.app.domain.OAuthKeyImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthKeyImporterTest {

    @Test
    fun derivesRfc7636S256CodeChallengeCorrectly() {
        // RFC 7636 Appendix B official test vector
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, OAuthKeyImporter.deriveS256Challenge(verifier))
    }

    @Test
    fun buildsValidOpenRouterAuthUrlAndParsesCallbackParams() {
        val pair = OAuthKeyImporter.generatePkcePair()
        assertTrue(pair.codeVerifier.length >= 43)
        assertTrue(pair.codeChallenge.length >= 43)

        val url = OAuthKeyImporter.buildOpenRouterAuthUrl(
            callbackUrl = "http://127.0.0.1:45678/callback",
            codeChallenge = pair.codeChallenge
        )
        assertTrue(url.startsWith("https://openrouter.ai/auth?"))
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("callback_url=http%3A%2F%2F127.0.0.1%3A45678%2Fcallback"))

        val params = OAuthKeyImporter.parseQueryParams("/callback?code=abc_123&state=ok")
        assertEquals("abc_123", params["code"])
        assertEquals("ok", params["state"])
    }

    @Test
    fun detectsGeminiOpenRouterAndOpenAiKeysSafely() {
        val geminiLegacy = OAuthKeyImporter.detectKeyInText("AIzaSyD1234567890abcdefghijklmnopqrs")
        assertNotNull(geminiLegacy)
        assertEquals(AiProvider.GEMINI, geminiLegacy!!.provider)

        val geminiNewAq = OAuthKeyImporter.detectKeyInText("AQ.Ab8RN6L1234567890abcdefghijkW1cA")
        assertNotNull(geminiNewAq)
        assertEquals(AiProvider.GEMINI, geminiNewAq!!.provider)

        val openRouter = OAuthKeyImporter.detectKeyInText("sk-or-v1-0e6f44a47a05f1dad2ad7e88c4c1d6b7")
        assertNotNull(openRouter)
        assertEquals(AiProvider.OPENROUTER, openRouter!!.provider)

        val openAi = OAuthKeyImporter.detectKeyInText("sk-proj-1234567890abcdefghijklmnop")
        assertNotNull(openAi)
        assertEquals(AiProvider.OPENAI_COMPATIBLE, openAi!!.provider)

        assertNull(OAuthKeyImporter.detectKeyInText("一般文字不是金鑰"))
        assertNull(OAuthKeyImporter.detectKeyInText("AIza short"))
    }

    @Test
    fun validatesTruncatedAndInvalidKeysWithClearFeedback() {
        val truncated = OAuthKeyImporter.validateKeyInput("AQ.Ab8...W1cA")
        assertTrue(!truncated.isValid)
        assertTrue(truncated.message.contains("省略"))

        val withSpace = OAuthKeyImporter.validateKeyInput("AQ.Ab8RN6L1234567890 abcdefghijkW1cA")
        assertTrue(!withSpace.isValid)

        val ok = OAuthKeyImporter.validateKeyInput("AQ.Ab8RN6L1234567890abcdefghijkW1cA")
        assertTrue(ok.isValid)
        assertEquals(AiProvider.GEMINI, ok.detectedProvider)
    }
}
