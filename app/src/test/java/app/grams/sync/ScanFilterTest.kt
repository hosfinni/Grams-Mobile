package app.grams.sync

import app.grams.data.settings.AppSettings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanFilterTest {

    private val camera = "DCIM/Camera/"

    @Test
    fun `default settings back up the camera folder only`() {
        val filter = ScanFilter(AppSettings())
        assertTrue(filter.accepts("image/jpeg", camera, 1))
        assertTrue(filter.accepts("video/mp4", camera, 1))
        assertFalse(filter.accepts("image/png", "Pictures/Screenshots/", 1))
    }

    @Test
    fun `files written by reverse sync are never uploaded again`() {
        val filter = ScanFilter(AppSettings(allFolders = true))
        assertFalse(filter.accepts("image/jpeg", "Pictures/Grams/", 1))
        assertTrue(filter.accepts("image/jpeg", "Pictures/Screenshots/", 1))
    }

    @Test
    fun `media types and start date are respected`() {
        val filter = ScanFilter(AppSettings(includeVideos = false, uploadSince = 1_000))
        assertFalse(filter.accepts("video/mp4", camera, 5_000))
        assertFalse(filter.accepts("image/jpeg", camera, 500))
        assertTrue(filter.accepts("image/jpeg", camera, 5_000))
    }

    @Test
    fun `subfolders of a chosen folder are included`() {
        val filter = ScanFilter(AppSettings(folders = setOf(camera)))
        assertTrue(filter.accepts("image/x-adobe-dng", "DCIM/Camera/Raw/", 1))
        assertFalse(filter.accepts("image/jpeg", "DCIM/Other/", 1))
    }
}
