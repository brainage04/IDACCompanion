package com.brainage04.idaccompanion

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val DARK_LUMINANCE = 0.2f
private const val LIGHT_LUMINANCE = 0.8f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemDarkModeTest {
    private fun windowBackground(): Int {
        val context: Context = RuntimeEnvironment.getApplication()
        context.setTheme(R.style.Theme_IdacCompanion)
        val value = TypedValue()
        assertTrue(context.theme.resolveAttribute(android.R.attr.windowBackground, value, true))
        return value.data
    }

    @Test
    @Config(qualifiers = "night")
    fun nightDeviceStartsOnDarkWindow() {
        assertTrue(Color.luminance(windowBackground()) < DARK_LUMINANCE)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun dayDeviceStartsOnLightWindow() {
        assertTrue(Color.luminance(windowBackground()) > LIGHT_LUMINANCE)
    }
}
