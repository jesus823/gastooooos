package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ui.webapp.WebViewNativeBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Gastos Leydy", appName)
  }

  @Test
  fun `polyfill injects active BuildConfig version badge`() {
    assertEquals("6.4", BuildConfig.VERSION_NAME)
    val js = WebViewNativeBridge.PRINT_POLYFILL_JS
    assertTrue(js.contains("window.__androidAppVersion = '6.4';"))
    assertTrue(js.contains("data-android-app-version"))
    assertTrue(js.contains("goBtn.className = 'go'"))
    assertTrue(js.contains("MONTH_BADGE_COLORS"))
    assertTrue(js.contains("enhanceIngresoAndMonthBadge"))
    assertTrue(js.contains("android-menu-q-group"))
    assertTrue(js.contains("bindIngresoZeroClear"))
    assertTrue(js.contains("data-inc]:focus::placeholder"))
    assertTrue(WebViewNativeBridge.PREHIDE_AUTH_BOX_JS.contains("#authBox:not(.in)"))
  }
}
