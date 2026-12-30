// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.dialogs

import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.CloseIcon
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.LayoutUtilsCustom
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.latin.utils.getActivity
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.previewDark
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.contentTextDirectionStyle
import helium314.keyboard.settings.initPreview
import helium314.keyboard.settings.layouts.VisualLayoutEditorDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun LayoutEditDialog(
    onDismissRequest: () -> Unit,
    layoutType: LayoutType,
    initialLayoutName: String,
    startContent: String? = null,
    locale: Locale? = null,
    onEdited: (newLayoutName: String) -> Unit = { },
    isNameValid: ((String) -> Boolean)?
) {
    val ctx = LocalContext.current
    val startIsCustom = LayoutUtilsCustom.isCustomLayout(initialLayoutName)
    val initialDisplayName = if (startIsCustom) LayoutUtilsCustom.getDisplayName(initialLayoutName)
        else initialLayoutName.getStringResourceOrName("layout_", ctx)
    val initialContent = startContent ?: LayoutUtilsCustom.getLayoutFile(initialLayoutName, layoutType, ctx).readText()

    val checkNameValid: (String) -> Boolean = { displayName ->
        (startIsCustom && LayoutUtilsCustom.getLayoutName(displayName, layoutType, locale) == initialLayoutName)
                || isNameValid?.let { it(LayoutUtilsCustom.getLayoutName(displayName, layoutType, locale)) } == true
    }

    val save: (displayName: String, content: String) -> Unit = { displayName, content ->
        val newLayoutName = LayoutUtilsCustom.getLayoutName(displayName, layoutType, locale)
        if (startIsCustom && initialLayoutName != newLayoutName) {
            LayoutUtilsCustom.getLayoutFile(initialLayoutName, layoutType, ctx).delete()
            SubtypeSettings.onRenameLayout(layoutType, initialLayoutName, newLayoutName, ctx)
        }
        LayoutUtilsCustom.getLayoutFile(newLayoutName, layoutType, ctx).writeText(content)
        LayoutUtilsCustom.onLayoutFileChanged()
        onEdited(newLayoutName)
        (ctx.getActivity() as? SettingsActivity)?.prefChanged()
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
    }

    // null while the visual editor is shown, the layout content while the plain text editor is shown
    var textEditorContent by rememberSaveable { mutableStateOf<String?>(null) }
    val content = textEditorContent
    if (content == null) {
        VisualLayoutEditorDialog(
            onDismissRequest = onDismissRequest,
            layoutType = layoutType,
            initialDisplayName = initialDisplayName,
            initialContent = initialContent,
            canEditName = isNameValid != null,
            checkNameValid = checkNameValid,
            onOpenTextEditor = { textEditorContent = it },
            onSave = save,
        )
    } else {
        TextLayoutEditor(
            onDismissRequest = { textEditorContent = null },
            onConfirmed = save,
            initialDisplayName = initialDisplayName,
            initialContent = content,
            canEditName = isNameValid != null,
            checkNameValid = checkNameValid,
        )
    }
}

// the error toast is raised from a coroutine, where no composition (and thus no stringResource) is available
@Suppress("LocalContextGetResourceValueCall")
@Composable
private fun TextLayoutEditor(
    onDismissRequest: () -> Unit,
    onConfirmed: (displayName: String, content: String) -> Unit,
    initialDisplayName: String,
    initialContent: String,
    canEditName: Boolean,
    checkNameValid: (String) -> Boolean,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope { Dispatchers.IO }
    var displayNameValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initialDisplayName))
    }
    val nameValid = displayNameValue.text.isNotBlank() && checkNameValid(displayNameValue.text)

    TextInputDialog(
        onDismissRequest = {
            errorJob?.cancel()
            onDismissRequest()
        },
        onConfirmed = { onConfirmed(displayNameValue.text, it) },
        confirmButtonText = stringResource(R.string.save),
        initialText = initialContent,
        singleLine = false,
        title = {
            if (!canEditName)
                Text(displayNameValue.text)
            else
                TextField(
                    value = displayNameValue,
                    onValueChange = { displayNameValue = it },
                    isError = !nameValid,
                    supportingText = { if (!nameValid) Text(stringResource(R.string.name_invalid)) },
                    trailingIcon = { if (!nameValid) CloseIcon(R.string.name_invalid) },
                    textStyle = contentTextDirectionStyle,
                )
        },
        checkTextValid = { text ->
            val valid = LayoutUtilsCustom.checkLayout(text, ctx)
            errorJob?.cancel()
            if (!valid) {
                errorJob = scope.launch {
                    val message = Log.getLog(10)
                        .lastOrNull { it.tag == "LayoutUtilsCustom" }?.message
                        ?.split("\n")?.take(2)?.joinToString("\n")
                    delay(3000)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(ctx, ctx.getString(R.string.layout_error, message), Toast.LENGTH_LONG).show()
                    }
                }
            }
            valid && nameValid // don't allow saving with invalid name, but inform user about issues with layout content
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = false),
        modifier = Modifier.windowInsetsPadding(WindowInsets.ime.exclude(WindowInsets.systemBars))
            .padding(horizontal = 16.dp), // dialog is rather wide, but shouldn't go all the way to the screen edges
        reducePadding = true,
    )
}

// the job is here (outside the composable to make sure old jobs are canceled
private var errorJob: Job? = null

@Preview
@Composable
private fun Preview() {
    val content = LocalContext.current.assets.open("layouts/main/dvorak.json").reader().readText()
    initPreview(LocalContext.current)
    Theme(previewDark) {
        LayoutEditDialog({}, LayoutType.MAIN, "qwerty", locale = Locale.ENGLISH, startContent = content) { true }
    }
}
