package com.brainage04.idaccompanion

import android.content.Intent
import com.brainage04.idaccompanion.app.Tab
import com.brainage04.idaccompanion.domain.DisplayLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LaunchOptionsTest {
    @Test
    fun unknownNamesLeaveOtherLaunchOptionsIntact() {
        val intent = Intent().putExtra("idac.tab", "Removed").putExtra("idac.language", "?").putExtra("idac.query", "ae86")
        val options = intent.launchOptions()
        assertNull(options.tab)
        assertNull(options.language)
        assertEquals("ae86", options.catalogQuery)

        val valid = intent.putExtra("idac.tab", "catalog").putExtra("idac.language", "ENGLISH").launchOptions()
        assertEquals(Tab.Catalog, valid.tab)
        assertEquals(DisplayLanguage.English, valid.language)
    }
}
