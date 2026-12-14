package com.aistudiomobile.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun mediaPermissionOnlyForAiStudio() {
        assertTrue(AppLogic.isMediaPermissionHost("aistudio.google.com"))
        assertFalse(AppLogic.isMediaPermissionHost("accounts.google.com"))
        assertFalse(AppLogic.isMediaPermissionHost("drive.google.com"))
        assertFalse(AppLogic.isMediaPermissionHost(null))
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
}
