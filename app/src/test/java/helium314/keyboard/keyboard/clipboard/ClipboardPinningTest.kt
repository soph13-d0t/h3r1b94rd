// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.core.content.edit
import helium314.keyboard.ShadowInputMethodManager2
import helium314.keyboard.ShadowInputMethodService
import helium314.keyboard.ShadowLocaleManagerCompat
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.getCodeForToolbarKey
import helium314.keyboard.latin.utils.getEnabledClipboardToolbarKeys
import helium314.keyboard.latin.utils.getEnabledToolbarKeys
import helium314.keyboard.latin.utils.getPinnedToolbarKeys
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.utils.upgradeToolbarPrefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [
    ShadowLocaleManagerCompat::class,
    ShadowInputMethodManager2::class,
    ShadowInputMethodService::class,
])
class ClipboardPinningTest {
    private lateinit var ime: LatinIME
    private lateinit var dao: ClipboardDao

    @Before fun setup() {
        ShadowInputMethodService.reset()
        ime = Robolectric.setupService(LatinIME::class.java)
        dao = ClipboardDao.getInstance(ime)!!.apply {
            listener = null
            clear()
        }
    }

    @After fun cleanup() {
        dao.listener = null
        dao.clear()
        ime.prefs().edit()
            .remove(Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST)
            .remove(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS)
            .remove(Settings.PREF_ENABLE_CLIPBOARD_HISTORY)
            .remove(Settings.PREF_SUGGEST_CLIPBOARD_CONTENT)
            .commit()
        Settings.getInstance().onSharedPreferenceChanged(ime.prefs(), null)
    }

    @Test fun displayItemsGroupPinnedAndRecentSectionsInConfiguredOrder() {
        assertTrue(buildClipboardDisplayItems(emptyList(), pinnedFirst = true).isEmpty())

        val pinned = ClipboardHistoryEntry(1L, 100L, true, "pinned", null, null)
        val recent = ClipboardHistoryEntry(2L, 200L, false, "recent", null, null)

        val onlyRecent = buildClipboardDisplayItems(listOf(recent), pinnedFirst = true)
        assertEquals(2, onlyRecent.size)
        assertEquals(ClipboardListItem.SectionHeader(false), onlyRecent[0])
        assertEquals(2L, (onlyRecent[1] as ClipboardListItem.ClipItem).id)

        val onlyPinned = buildClipboardDisplayItems(listOf(pinned), pinnedFirst = false)
        assertEquals(2, onlyPinned.size)
        assertEquals(ClipboardListItem.SectionHeader(true), onlyPinned[0])
        assertEquals(1L, (onlyPinned[1] as ClipboardListItem.ClipItem).id)

        val pinnedFirstItems = buildClipboardDisplayItems(listOf(pinned, recent), pinnedFirst = true)
        assertEquals(
            listOf(ClipboardListItem.SectionHeader(true), 1L, ClipboardListItem.SectionHeader(false), 2L),
            pinnedFirstItems.map { if (it is ClipboardListItem.ClipItem) it.id else it }
        )

        val recentFirstItems = buildClipboardDisplayItems(listOf(recent, pinned), pinnedFirst = false)
        assertEquals(
            listOf(ClipboardListItem.SectionHeader(false), 2L, ClipboardListItem.SectionHeader(true), 1L),
            recentFirstItems.map { if (it is ClipboardListItem.ClipItem) it.id else it }
        )
    }

    @Test fun pinToolbarKeyIsClipboardOnlyAndEnabledOnUpgrade() {
        val prefs = ime.prefs()
        val clipboardDefaults = getEnabledClipboardToolbarKeys(prefs)
        assertTrue(ToolbarKey.PIN_CLIPBOARD in clipboardDefaults)
        assertEquals(
            clipboardDefaults.indexOf(ToolbarKey.CLEAR_CLIPBOARD) - 1,
            clipboardDefaults.indexOf(ToolbarKey.PIN_CLIPBOARD),
        )
        assertFalse(ToolbarKey.PIN_CLIPBOARD in getEnabledToolbarKeys(prefs))
        assertFalse(ToolbarKey.PIN_CLIPBOARD in getPinnedToolbarKeys(prefs))
        assertEquals(KeyCode.CLIPBOARD_PIN_MODE, getCodeForToolbarKey(ToolbarKey.PIN_CLIPBOARD))

        // users upgrading from an older clipboard toolbar pref get the pin key enabled before clear history
        val legacyClipboardPref = listOf(
            "${ToolbarKey.CLEAR_CLIPBOARD.name}${Separators.KV}true",
            "${ToolbarKey.CLOSE_HISTORY.name}${Separators.KV}true",
        ).joinToString(Separators.ENTRY)
        prefs.edit { putString(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, legacyClipboardPref) }
        upgradeToolbarPrefs(prefs)
        assertEquals(
            listOf(ToolbarKey.PIN_CLIPBOARD, ToolbarKey.CLEAR_CLIPBOARD, ToolbarKey.CLOSE_HISTORY),
            getEnabledClipboardToolbarKeys(prefs),
        )

        // an explicit opt-out is preserved on later upgrades
        val optedOutPref = prefs.getString(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, "")!!
            .replace(
                "${ToolbarKey.PIN_CLIPBOARD.name}${Separators.KV}true",
                "${ToolbarKey.PIN_CLIPBOARD.name}${Separators.KV}false"
            )
        prefs.edit { putString(Settings.PREF_CLIPBOARD_TOOLBAR_KEYS, optedOutPref) }
        upgradeToolbarPrefs(prefs)
        assertFalse(ToolbarKey.PIN_CLIPBOARD in getEnabledClipboardToolbarKeys(prefs))
    }

    @Test fun daoPinningTracksStateAndProtectsPinnedEntries() {
        val now = System.currentTimeMillis()
        dao.insertNewEntry(now - 2000, true, "keep pinned", null, null, null)
        dao.insertNewEntry(now - 1000, false, "delete me", null, null, null)
        val pinnedId = dao.findByText("keep pinned")!!.id
        val recentId = dao.findByText("delete me")!!.id

        assertTrue(dao.isPinnedById(pinnedId))
        assertFalse(dao.isPinnedById(recentId))
        assertTrue(dao.isPinnedById(Long.MAX_VALUE)) // unknown ids are treated as protected

        assertFalse(dao.deleteClipById(pinnedId))
        assertNotNull(dao.get(pinnedId))
        assertTrue(dao.deleteClipById(recentId))
        assertNull(dao.get(recentId))

        // toggling returns the new state
        assertEquals(false, dao.togglePinned(pinnedId))
        assertFalse(dao.isPinnedById(pinnedId))
        assertEquals(true, dao.togglePinned(pinnedId))
        assertTrue(dao.isPinnedById(pinnedId))
        assertNull(dao.togglePinned(Long.MAX_VALUE))

        val manager = ime.clipboardHistoryManager
        assertFalse(manager.canRemoveById(pinnedId))
        assertFalse(manager.removeEntryById(pinnedId))
        assertEquals(listOf("keep pinned"), manager.getAllHistoryEntries().map { it.text })
    }

    @Test fun sensitiveClipsAreNotStoredInHistory() {
        val prefs = ime.prefs()
        prefs.edit { putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, true) }
        Settings.getInstance().onSharedPreferenceChanged(prefs, Settings.PREF_ENABLE_CLIPBOARD_HISTORY)
        val clipboard = ime.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        clipboard.setPrimaryClip(ClipData.newPlainText("plain", "ordinary clip"))
        ime.clipboardHistoryManager.onPrimaryClipChanged()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertNotNull(dao.findByText("ordinary clip"))

        val sensitive = ClipData.newPlainText("secret", "top secret token")
        sensitive.description.extras = PersistableBundle().apply {
            putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
        clipboard.setPrimaryClip(sensitive)
        ime.clipboardHistoryManager.onPrimaryClipChanged()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertNull(dao.findByText("top secret token"))
    }

    @Test fun quickPinButtonTogglesPinningAndHidesForSensitiveContent() {
        val prefs = ime.prefs()
        prefs.edit {
            putBoolean(Settings.PREF_ENABLE_CLIPBOARD_HISTORY, true)
            putBoolean(Settings.PREF_SUGGEST_CLIPBOARD_CONTENT, true)
        }
        Settings.getInstance().onSharedPreferenceChanged(prefs, Settings.PREF_ENABLE_CLIPBOARD_HISTORY)
        Settings.getInstance().onSharedPreferenceChanged(prefs, Settings.PREF_SUGGEST_CLIPBOARD_CONTENT)
        val clipboard = ime.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("snippet", "quick pin snippet")
        clipboard.setPrimaryClip(clip)
        // Robolectric stamps clips with uptime, Android with wall time
        ReflectionHelpers.callInstanceMethod<Any?>(
            clip.description,
            "setTimestamp",
            ReflectionHelpers.ClassParameter.from(Long::class.javaPrimitiveType!!, System.currentTimeMillis())
        )
        ime.clipboardHistoryManager.onPrimaryClipChanged()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val parent = FrameLayout(ime)
        val normalEditor = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        val suggestion = ime.clipboardHistoryManager.getClipboardSuggestionView(normalEditor, parent)
        assertNotNull(suggestion)
        val pinButton = suggestion.findViewById<View>(R.id.clipboard_suggestion_pin)
        assertNotNull(pinButton)
        assertFalse(pinButton.isSelected)

        pinButton.performClick()
        assertTrue(pinButton.isSelected)
        assertTrue(dao.findByText("quick pin snippet")!!.isPinned)

        pinButton.performClick()
        assertFalse(pinButton.isSelected)
        assertFalse(dao.findByText("quick pin snippet")!!.isPinned)

        // password fields never offer pinning
        val passwordEditor = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val passwordSuggestion = ime.clipboardHistoryManager.getClipboardSuggestionView(passwordEditor, parent)
        assertNotNull(passwordSuggestion)
        assertEquals(View.GONE, passwordSuggestion.findViewById<View>(R.id.clipboard_suggestion_pin).visibility)
    }
}
