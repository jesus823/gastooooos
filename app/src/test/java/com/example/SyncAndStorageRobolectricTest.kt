package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.reminders.AdditionalExpenseItem
import com.example.reminders.CloudAlarmRecord
import com.example.reminders.FixedExpenseItem
import com.example.reminders.QuincenaType
import com.example.reminders.ReminderSettings
import com.example.reminders.ReminderStorage
import com.example.ui.webapp.WebViewNativeBridge
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncAndStorageRobolectricTest {

  private lateinit var context: Context
  private lateinit var storage: ReminderStorage

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    context.getSharedPreferences("gastos_leydy_reminders", Context.MODE_PRIVATE)
      .edit()
      .clear()
      .commit()
    storage = ReminderStorage(context)
  }

  @Test
  fun `switchSyncedMonth preserves Diciembre items and adicionales across Enero round trip`() {
    val decLuz = FixedExpenseItem(
      id = "q05_luz",
      name = "Luz",
      valueText = "3",
      isPaidInWeb = false,
      isMonitored = true,
      isFixed = true,
    )
    val initial = ReminderSettings(
      syncedMonth = 12,
      syncedYear = 2026,
    ).let {
      it.copy(q05 = it.q05.copy(items = listOf(decLuz)))
    }
    storage.saveSettings(initial)
    storage.saveAdditionalItems(
      "2026-12",
      listOf(AdditionalExpenseItem(id = "adic_1", name = "Taxi", valueText = "20.000", isPaid = false)),
    )

    val janState = storage.switchSyncedMonth(targetMonth = 1, targetYear = 2027)
    assertEquals(1, janState.syncedMonth)
    assertEquals(2027, janState.syncedYear)
    assertTrue(janState.q05.items.isEmpty())
    assertTrue(storage.loadAdditionalItems("2027-01").isEmpty())

    val restoredDec = storage.switchSyncedMonth(targetMonth = 12, targetYear = 2026)
    assertEquals(12, restoredDec.syncedMonth)
    assertEquals(2026, restoredDec.syncedYear)
    assertEquals(1, restoredDec.q05.items.size)
    assertEquals("Luz", restoredDec.q05.items.first().name)
    assertEquals("3", restoredDec.q05.items.first().valueText)
    assertTrue(restoredDec.q05.items.first().isMonitored)

    val decAdic = storage.loadAdditionalItems("2026-12")
    assertEquals(1, decAdic.size)
    assertEquals("Taxi", decAdic.first().name)
    assertEquals("20.000", decAdic.first().valueText)
  }

  @Test
  fun `applyCloudRecord preserves unpushed local edits even with device clock skew`() {
    storage.saveSettings(ReminderSettings(syncedMonth = 12, syncedYear = 2026))
    // Simulate a previous push at device clock = 1_000_000 when server clock was ahead = 5_000_000
    storage.markCloudPushSucceeded(
      userId = "11111111-1111-1111-1111-111111111111",
      userEmail = "ladyandres8@gmail.com",
      updatedAtMillis = 5_000_000L,
      pushedLocalEditMillis = 1_000_000L,
    )
    // User edits Gastos Adicionales locally -> timestamp uses System.currentTimeMillis() > 1_000_000L
    storage.saveAdditionalItems(
      "2026-12",
      listOf(AdditionalExpenseItem(id = "a1", name = "Domicilio", valueText = "15.000", isPaid = false)),
    )
    storage.markUserEdited(timestampMillis = 2_000_000L)

    // Cloud record has older/server-skewed adicionales (empty) with updatedAtMillis = 6_000_000L
    val cloudMonthly = JSONObject().apply {
      put(
        "2026-12",
        JSONObject().apply {
          put("q05", JSONArray())
          put("q20", JSONArray())
          put("adicionales", JSONArray())
          put("adicionalesUpdatedAt", 6_000_000L)
        },
      )
    }
    val cloudRecord = CloudAlarmRecord(
      userId = "11111111-1111-1111-1111-111111111111",
      userEmail = "ladyandres8@gmail.com",
      settingsJson = JSONObject(),
      monthlyItemsJson = cloudMonthly,
      updatedAtMillis = 6_000_000L,
    )

    storage.applyCloudRecord(cloudRecord)
    val preserved = storage.loadAdditionalItems("2026-12")
    assertEquals(1, preserved.size)
    assertEquals("Domicilio", preserved.first().name)
    assertEquals("15.000", preserved.first().valueText)
  }

  @Test
  fun `applyCloudRecord adopts remote Device B items when local edits were already pushed`() {
    storage.saveSettings(ReminderSettings(syncedMonth = 12, syncedYear = 2026))
    val nowMs = System.currentTimeMillis()
    storage.saveAdditionalItems(
      "2026-12",
      listOf(AdditionalExpenseItem(id = "a1", name = "Antiguo", valueText = "5.000", isPaid = false)),
    )
    storage.markUserEdited(timestampMillis = nowMs + 1000L)
    storage.markCloudPushSucceeded(
      userId = "11111111-1111-1111-1111-111111111111",
      userEmail = "ladyandres8@gmail.com",
      updatedAtMillis = nowMs + 1000L,
      pushedLocalEditMillis = nowMs + 5000L,
    )

    val remoteArr = JSONArray().put(
      JSONObject().apply {
        put("id", "b1")
        put("name", "Nuevo Otro Dispositivo")
        put("valueText", "88.000")
        put("isPaid", true)
      },
    )
    val cloudMonthly = JSONObject().apply {
      put(
        "2026-12",
        JSONObject().apply {
          put("q05", JSONArray())
          put("q20", JSONArray())
          put("adicionales", remoteArr)
          put("adicionalesUpdatedAt", nowMs + 10_000L)
        },
      )
    }
    val cloudRecord = CloudAlarmRecord(
      userId = "11111111-1111-1111-1111-111111111111",
      userEmail = "ladyandres8@gmail.com",
      settingsJson = JSONObject(),
      monthlyItemsJson = cloudMonthly,
      updatedAtMillis = nowMs + 10_000L,
    )

    storage.applyCloudRecord(cloudRecord)
    val synced = storage.loadAdditionalItems("2026-12")
    assertEquals(1, synced.size)
    assertEquals("Nuevo Otro Dispositivo", synced.first().name)
    assertEquals("88.000", synced.first().valueText)
    assertTrue(synced.first().isPaid)
  }

  @Test
  fun `WebViewNativeBridge forwards sync errors and saves adicionales per month`() {
    val messages = mutableListOf<String>()
    val saved = mutableMapOf<String, String>()
    val bridge = WebViewNativeBridge(
      context = context,
      webViewProvider = { null },
      onMessage = { messages += it },
      onOpenEditar = {},
      onWebSnapshotSynced = {},
      onGetAdicionalesJson = { mk -> saved[mk] ?: "[]" },
      onSaveAdicionalesJson = { mk, json -> saved[mk] = json },
    )

    bridge.notifyCloudSyncError("No se pudo guardar en Supabase (403)")
    assertEquals(listOf("No se pudo guardar en Supabase (403)"), messages)

    bridge.saveAdicionalesJson("2026-12", """[{"id":"1","name":"Taxi","valueText":"20.000","isPaid":false}]""")
    assertTrue(bridge.getAdicionalesJson("2026-12").contains("Taxi"))
    assertEquals("[]", bridge.getAdicionalesJson("2027-01"))
  }
}
