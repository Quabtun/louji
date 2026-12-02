package com.quabtun.louji.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiUrlValidatorTest {

    @Test
    fun acceptsPublicHttpsBaseUrls() {
        assertNull(AiUrlValidator.validateBaseUrl("https://api.deepseek.com/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://api.openai.com/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://example.com"))
    }

    @Test
    fun appendsChatCompletionsExactlyOnce() {
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiUrlValidator.chatCompletionsUrl("https://api.deepseek.com/v1"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiUrlValidator.chatCompletionsUrl("https://api.deepseek.com/v1/"),
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiUrlValidator.chatCompletionsUrl(
                "https://api.deepseek.com/v1/chat/completions",
            ),
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            AiUrlValidator.chatCompletionsUrl(
                "https://api.deepseek.com/v1/chat/completions/",
            ),
        )
    }

    @Test
    fun rejectsInsecureOrMalformedUrls() {
        listOf(
            "http://api.deepseek.com/v1",
            "api.deepseek.com/v1",
            "https://",
            "https://example",
            "https://user:pass@example.com/v1",
            "https://example.com/v1?token=abc",
            "https://example.com/v1#fragment",
            "https://exa mple.com/v1",
        ).forEach { url ->
            assertNotNull("应该拒绝：$url", AiUrlValidator.validateBaseUrl(url))
        }
    }

    @Test
    fun rejectsLoopbackPrivateAndMetadataAddresses() {
        listOf(
            "https://localhost/v1",
            "https://api.localhost/v1",
            "https://127.0.0.1/v1",
            "https://127.8.9.10/v1",
            "https://0.0.0.0/v1",
            "https://10.0.0.1/v1",
            "https://172.16.0.1/v1",
            "https://172.31.255.254/v1",
            "https://192.168.1.1/v1",
            "https://169.254.169.254/latest/meta-data",
            "https://100.64.0.1/v1",
            "https://[::1]/v1",
            "https://[0:0:0:0:0:ffff:7f00:1]/v1",
            "https://[fe80::1]/v1",
            "https://[fd00::1]/v1",
            "https://[64:ff9b::7f00:1]/v1",
            "https://[2002:7f00:1::1]/v1",
        ).forEach { url ->
            assertTrue("应该拒绝：$url", AiUrlValidator.validateBaseUrl(url) != null)
        }
    }

    @Test
    fun allowsPublicAddressesNearPrivateRanges() {
        assertNull(AiUrlValidator.validateBaseUrl("https://11.0.0.1/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://172.15.0.1/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://172.32.0.1/v1"))
        assertNull(AiUrlValidator.validateBaseUrl("https://8.8.8.8/v1"))
    }
}
