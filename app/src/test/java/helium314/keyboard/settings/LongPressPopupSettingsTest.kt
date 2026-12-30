// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

import android.content.Context
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.common.Constants.Separators
import helium314.keyboard.latin.common.Constants.Subtype.ExtraValue
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.SettingsSubtype
import helium314.keyboard.latin.utils.POPUP_KEYS_LANGUAGE
import helium314.keyboard.latin.utils.POPUP_KEYS_LANGUAGE_PRIORITY
import helium314.keyboard.latin.utils.POPUP_KEYS_LAYOUT
import helium314.keyboard.latin.utils.POPUP_KEYS_NUMBER
import helium314.keyboard.latin.utils.POPUP_KEYS_SYMBOLS
import helium314.keyboard.latin.utils.prefs
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class LongPressPopupSettingsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.prefs()
    private val subtype = SettingsSubtype(Locale.US, "")

    @Before fun setup() = clearPopupPrefs()

    @After fun cleanup() = clearPopupPrefs()

    private fun clearPopupPrefs() {
        prefs.edit {
            remove(Settings.PREF_POPUP_KEYS_ORDER)
            remove(Settings.PREF_POPUP_KEYS_HINT_ORDER)
            remove(Settings.PREF_SELECTED_SUBTYPE)
        }
    }

    @Test fun parseAndSerializeRoundTrip() {
        val parsed = parsePopupOrder(POPUP_ORDER_NUMBERS_SYMBOLS_FIRST)
        assertEquals(
            listOf(POPUP_KEYS_NUMBER, POPUP_KEYS_SYMBOLS, POPUP_KEYS_LANGUAGE_PRIORITY, POPUP_KEYS_LAYOUT, POPUP_KEYS_LANGUAGE),
            parsed.map { it.key }
        )
        assertTrue(parsed.all { it.enabled })
        assertEquals(POPUP_ORDER_NUMBERS_SYMBOLS_FIRST, serializePopupOrder(parsed))

        val withDisabled = parsePopupOrder(
            "$POPUP_KEYS_NUMBER${Separators.KV}true${Separators.ENTRY}$POPUP_KEYS_SYMBOLS${Separators.KV}false"
        )
        assertEquals(
            listOf(PopupOrderEntry(POPUP_KEYS_NUMBER, true), PopupOrderEntry(POPUP_KEYS_SYMBOLS, false)),
            withDisabled
        )

        // malformed entries are skipped instead of crashing
        assertTrue(parsePopupOrder("garbage${Separators.ENTRY}$POPUP_KEYS_NUMBER${Separators.KV}maybe").isEmpty())
    }

    @Test fun presetsAreClassified() {
        assertEquals(
            PopupOrderChoice.NUMBERS_AND_SYMBOLS_FIRST,
            classifyPopupOrderChoice(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder)
        )
        assertEquals(
            PopupOrderChoice.LANGUAGE_CHARACTERS_FIRST,
            classifyPopupOrderChoice(LANGUAGE_FIRST_ORDERS.popupOrder, LANGUAGE_FIRST_ORDERS.hintOrder)
        )
        assertEquals(
            PopupOrderChoice.DEFAULT,
            classifyPopupOrderChoice(Defaults.PREF_POPUP_KEYS_ORDER, Defaults.PREF_POPUP_KEYS_HINT_ORDER)
        )
        assertEquals(
            PopupOrderChoice.CUSTOM,
            classifyPopupOrderChoice(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, LANGUAGE_FIRST_ORDERS.hintOrder)
        )
    }

    @Test fun layoutOverridesInheritGlobalValues() {
        val global = resolveGlobalPopupOrderState(prefs)
        assertEquals(PopupOrderChoice.DEFAULT, global.choice)
        assertTrue(global.usesGlobal)

        assertTrue(applyGlobalPopupOrders(prefs, LANGUAGE_FIRST_ORDERS.popupOrder, LANGUAGE_FIRST_ORDERS.hintOrder))
        assertEquals(PopupOrderChoice.LANGUAGE_CHARACTERS_FIRST, resolveGlobalPopupOrderState(prefs).choice)

        // a subtype without its own values follows the global setting
        val inherited = resolveLayoutPopupOrderState(subtype, prefs)
        assertEquals(LANGUAGE_FIRST_ORDERS.popupOrder, inherited.popupOrder)
        assertTrue(inherited.usesGlobal)

        // a subtype with its own values wins over the global setting
        val overridden = subtype.withPopupOrders(
            NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder,
            NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder
        )
        val layoutState = resolveLayoutPopupOrderState(overridden, prefs)
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, layoutState.popupOrder)
        assertEquals(PopupOrderChoice.NUMBERS_AND_SYMBOLS_FIRST, layoutState.choice)
        assertTrue(layoutState.hasOverride)
    }

    @Test fun applyGlobalPopupOrdersReportsChanges() {
        assertTrue(
            applyGlobalPopupOrders(
                prefs,
                NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder,
                NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder
            )
        )
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, prefs.getString(Settings.PREF_POPUP_KEYS_ORDER, null))
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder, prefs.getString(Settings.PREF_POPUP_KEYS_HINT_ORDER, null))

        // unchanged values must not trigger another write
        assertFalse(
            applyGlobalPopupOrders(
                prefs,
                NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder,
                NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder
            )
        )

        // null clears the overrides, restoring the defaults
        assertTrue(applyGlobalPopupOrders(prefs, null, null))
        assertNull(prefs.getString(Settings.PREF_POPUP_KEYS_ORDER, null))
        assertNull(prefs.getString(Settings.PREF_POPUP_KEYS_HINT_ORDER, null))
        assertFalse(applyGlobalPopupOrders(prefs, null, null))
        assertEquals(PopupOrderChoice.DEFAULT, resolveGlobalPopupOrderState(prefs).choice)
    }

    @Test fun withPopupOrdersPreservesOtherExtras() {
        val base = SettingsSubtype(Locale.US, ExtraValue.ASCII_CAPABLE)
        val withOrders = base.withPopupOrders(
            NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder,
            NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder
        )
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, withOrders.getExtraValueOf(ExtraValue.POPUP_ORDER))
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder, withOrders.getExtraValueOf(ExtraValue.HINT_ORDER))
        assertTrue(withOrders.hasExtraValueOf(ExtraValue.ASCII_CAPABLE))
        assertEquals(Locale.US, withOrders.locale)

        val cleared = withOrders.withPopupOrders(null, null)
        assertNull(cleared.getExtraValueOf(ExtraValue.POPUP_ORDER))
        assertNull(cleared.getExtraValueOf(ExtraValue.HINT_ORDER))
        assertTrue(cleared.hasExtraValueOf(ExtraValue.ASCII_CAPABLE))

        // both values can be replaced independently
        val onlyPopup = withOrders.withPopupOrders(LANGUAGE_FIRST_ORDERS.popupOrder, NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder)
        assertEquals(LANGUAGE_FIRST_ORDERS.popupOrder, onlyPopup.getExtraValueOf(ExtraValue.POPUP_ORDER))
        assertEquals(NUMBERS_SYMBOLS_FIRST_ORDERS.hintOrder, onlyPopup.getExtraValueOf(ExtraValue.HINT_ORDER))
    }

    @Test fun currentKeyboardOverrideDetection() {
        assertFalse(currentKeyboardHasPopupOverride(prefs))

        prefs.edit {
            putString(
                Settings.PREF_SELECTED_SUBTYPE,
                subtype.withPopupOrders(NUMBERS_SYMBOLS_FIRST_ORDERS.popupOrder, null).toPref()
            )
        }
        assertTrue(currentKeyboardHasPopupOverride(prefs))

        prefs.edit { putString(Settings.PREF_SELECTED_SUBTYPE, subtype.toPref()) }
        assertFalse(currentKeyboardHasPopupOverride(prefs))
        assertNotNull(currentPreviewSubtype(prefs))
    }
}
