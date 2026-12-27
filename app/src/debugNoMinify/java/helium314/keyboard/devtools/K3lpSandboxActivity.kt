// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.devtools

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.util.Log
import android.widget.ScrollView
import android.widget.TextView
import helium314.keyboard.keyboard.internal.k3lp.Keyboard3LayoutParser
import helium314.keyboard.keyboard.internal.k3lp.Keyboard3ParseResult
import kotlinx.coroutines.runBlocking

/**
 * Debug-only sandbox that compiles a Keyboard3 file with k3lp and dumps the resulting layers.
 * Only part of the debugNoMinify variant, because k3lp is a beta JVM-only artifact that is
 * deliberately kept out of shipping builds.
 */
class K3lpSandboxActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val textView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(32, 32, 32, 32)
        }
        setContentView(ScrollView(this).apply { addView(textView) })
        textView.text = "parsing $LAYOUT_ASSET ..."

        Thread {
            val dump = try {
                val content = assets.open(LAYOUT_ASSET).bufferedReader().use { it.readText() }
                format(runBlocking { Keyboard3LayoutParser.parse(content, LAYOUT_ASSET) })
            } catch (e: Exception) {
                "failed to parse $LAYOUT_ASSET: $e"
            }
            Log.i(TAG, dump)
            runOnUiThread { textView.text = dump }
        }.start()
    }

    private fun format(result: Keyboard3ParseResult): String = buildString {
        when (result) {
            is Keyboard3ParseResult.Failure -> appendLine("FAILURE: ${result.error}")
            is Keyboard3ParseResult.Success -> result.layers.forEach { layer ->
                appendLine("layer '${layer.id}' (${layer.rows.size} rows)")
                layer.rows.forEachIndexed { index, row ->
                    appendLine("  $index: " + row.joinToString(" ") { if (it.isGap) "_" else it.label })
                }
            }
        }
        result.reports.forEach { appendLine("report: $it") }
    }

    private companion object {
        const val TAG = "K3lpSandbox"
        const val LAYOUT_ASSET = "layouts/k3lp/en-qwerty.xml"
    }
}
