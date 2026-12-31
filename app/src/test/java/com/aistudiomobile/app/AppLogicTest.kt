package com.aistudiomobile.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertArrayEquals
import java.io.ByteArrayOutputStream
import org.junit.Test

class AppLogicTest {

    @Test
    fun internalHostsAreExactMatchesOnly() {
        assertTrue(AppLogic.isInternalHost("aistudio.google.com"))
        assertTrue(AppLogic.isInternalHost("accounts.google.com"))
        assertTrue(AppLogic.isInternalHost("AISTUDIO.GOOGLE.COM"))
        // User-content and API suffixes must not inherit the signed-in shell.
        assertFalse(AppLogic.isInternalHost("evil.googleusercontent.com"))
        assertFalse(AppLogic.isInternalHost("storage.googleapis.com"))
        assertFalse(AppLogic.isInternalHost("gemini.google.com"))
        assertFalse(AppLogic.isInternalHost("aistudio.google.com.evil.example"))
        assertFalse(AppLogic.isInternalHost(null))
        assertFalse(AppLogic.isInternalHost(""))
    }

    @Test
    fun internalLinksRequireHttpsAndAnAllowedHost() {
        assertTrue(AppLogic.isSecureInternalUrl("https", "aistudio.google.com"))
        assertTrue(AppLogic.isSecureInternalUrl("HTTPS", "accounts.google.com"))
        assertTrue(AppLogic.isSecureInternalUrl("https", "aistudio.google.com", 443))
        assertFalse(AppLogic.isSecureInternalUrl("http", "aistudio.google.com"))
        assertFalse(AppLogic.isSecureInternalUrl("javascript", "aistudio.google.com"))
        assertFalse(AppLogic.isSecureInternalUrl("https", "aistudio.google.com", 8443))
        assertFalse(AppLogic.isSecureInternalUrl("https", "evil.googleusercontent.com"))
    }

    @Test
    fun mediaPermissionRequiresExactSecureAiStudioOrigin() {
        assertTrue(AppLogic.isMediaPermissionOrigin("https", "aistudio.google.com"))
        assertFalse(AppLogic.isMediaPermissionOrigin("http", "aistudio.google.com"))
        assertFalse(AppLogic.isMediaPermissionOrigin("https", "aistudio.google.com", 8443))
        assertFalse(AppLogic.isMediaPermissionOrigin("https", "accounts.google.com"))
        assertFalse(AppLogic.isMediaPermissionOrigin("https", "drive.google.com"))
        assertFalse(AppLogic.isMediaPermissionOrigin("https", null))
    }

    @Test
    fun sanitizeDownloadNameBlocksTraversalAndKeepsUnicode() {
        assertEquals("evil.txt", AppLogic.sanitizeDownloadName("../../evil.txt").substringAfterLast('_'))
        assertFalse(AppLogic.sanitizeDownloadName("a/b\\c:d.txt").contains('/'))
        assertFalse(AppLogic.sanitizeDownloadName("a/b\\c:d.txt").contains('\\'))
        assertEquals("download", AppLogic.sanitizeDownloadName("..."))
        assertEquals("download", AppLogic.sanitizeDownloadName(null))
        assertEquals("আমার ফাইল.pdf", AppLogic.sanitizeDownloadName("আমার ফাইল.pdf"))
    }

    @Test
    fun fileNameFromTitleAddsExtensionOnce() {
        assertEquals("My Chat.wav", AppLogic.fileNameFromTitle("My Chat", "wav"))
        assertEquals("My Chat.wav", AppLogic.fileNameFromTitle("My Chat.wav", "wav"))
        assertEquals("download.mp3", AppLogic.fileNameFromTitle(null, "mp3"))
        assertEquals("download", AppLogic.fileNameFromTitle("", null))
    }

    @Test
    fun acceptExtensionsBecomeMimeTypes() {
        val mimeFor = { ext: String ->
            mapOf("pdf" to "application/pdf", "png" to "image/png", "jpg" to "image/jpeg")[ext]
        }
        assertEquals(
            listOf("application/pdf", "image/png"),
            AppLogic.mimeTypesForAccept(listOf(".pdf,.png"), mimeFor)
        )
        assertEquals(
            listOf("image/*"),
            AppLogic.mimeTypesForAccept(listOf("image/*"), mimeFor)
        )
        assertEquals(
            emptyList<String>(),
            AppLogic.mimeTypesForAccept(listOf(".unknown"), mimeFor)
        )
    }

    @Test
    fun acceptWantsKind() {
        assertTrue(AppLogic.acceptWants(emptyList(), "image"))
        assertTrue(AppLogic.acceptWants(listOf("*/*"), "video"))
        assertTrue(AppLogic.acceptWants(listOf("image/png"), "image"))
        assertFalse(AppLogic.acceptWants(listOf("image/png"), "video"))
    }

    @Test
    fun clearSessionTokensMustMatchExactly() {
        assertTrue(AppLogic.tokensMatch("abc-123", "abc-123"))
        assertFalse(AppLogic.tokensMatch("abc-123", "abc-124"))
        assertFalse(AppLogic.tokensMatch("abc-123", "abc-1234"))
        assertFalse(AppLogic.tokensMatch(null, "abc-123"))
        assertFalse(AppLogic.tokensMatch("abc-123", null))
        assertFalse(AppLogic.tokensMatch("", "abc-123"))
    }

    @Test
    fun dataUrlPayloadPreservesPercentEncodedBinaryBytes() {
        val output = ByteArrayOutputStream()
        val url = "data:application/octet-stream,A%00%FF"
        DataUrlDecoder.copyPayload(url, url.indexOf(',') + 1, false, output)
        assertArrayEquals(byteArrayOf(0x41, 0x00, 0xFF.toByte()), output.toByteArray())
    }

    @Test
    fun dataUrlPayloadStreamsBase64AndPreservesPlus() {
        val binary = ByteArrayOutputStream()
        val encoded = "data:text/plain;base64,SGVsbG8gV29ybGQ%3D"
        DataUrlDecoder.copyPayload(encoded, encoded.indexOf(',') + 1, true, binary)
        assertEquals("Hello World", binary.toString(Charsets.UTF_8.name()))

        val text = ByteArrayOutputStream()
        val plain = "data:text/plain,plus+sign%20space"
        DataUrlDecoder.copyPayload(plain, plain.indexOf(',') + 1, false, text)
        assertEquals("plus+sign space", text.toString(Charsets.UTF_8.name()))
    }
}
