package io.github.mario2712.serientracker.domain

import io.github.mario2712.serientracker.ui.editseries.EditSeriesForm
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditFormTest {

    @Test
    fun `status and watcher are required`() {
        assertFalse(EditSeriesForm(title = "Dark").isValid)
        assertFalse(EditSeriesForm(title = "Dark", status = WatchStatus.WATCHING).isValid)
        assertFalse(EditSeriesForm(title = "Dark", watcher = Watcher.ME).isValid)
        assertFalse(EditSeriesForm(title = " ", status = WatchStatus.WATCHING, watcher = Watcher.ME).isValid)
        assertTrue(EditSeriesForm(title = "Dark", status = WatchStatus.WATCHING, watcher = Watcher.BOTH).isValid)
    }
}
