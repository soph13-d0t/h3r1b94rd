// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal.k3lp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.k3lp.lib.meta.source.SourceFileRef
import org.k3lp.lib.meta.source.TextSourceFile
import org.k3lp.lib.text.K3Descriptor
import org.k3lp.lib.text.K3String
import org.k3lp.lib.text.WillRequireMigrationToRichErrors
import org.k3lp.model.K3CompileResult
import org.k3lp.model.K3Model
import org.k3lp.model.compileToModel
import org.k3lp.model.key.K3KeyId
import org.k3lp.model.layer.K3TouchLayers

/**
 * A single key of a Keyboard3 layer, reduced to the information the keyboard needs to render it.
 * Geometry is kept as relative width, exactly like Keyboard3 defines it.
 */
data class Keyboard3Key(
    val id: String,
    /** Text the key emits, null for gap keys and action keys. */
    val output: String?,
    /** k3 descriptor of an action key, e.g. `@k3:action/backspace`. */
    val action: String?,
    /** Id of the layer this key switches to, null if the key does not switch layers. */
    val layerTarget: String?,
    val width: Float,
    val stretch: Boolean,
    val isGap: Boolean,
    val longPressIds: List<String>,
) {
    val label: String get() = output ?: action.orEmpty()
}

data class Keyboard3Layer(
    val id: String,
    val rows: List<List<Keyboard3Key>>,
)

sealed interface Keyboard3ParseResult {
    /** Compiler reports, including warnings for constructs the parser does not support yet. */
    val reports: List<String>

    data class Success(val layers: List<Keyboard3Layer>, override val reports: List<String>) : Keyboard3ParseResult
    data class Failure(val error: String, override val reports: List<String>) : Keyboard3ParseResult
}

/**
 * Adapter between the k3lp parser (Keyboard3, Unicode UTS #35 part 7) and this app.
 *
 * Deliberately knows nothing about rendering: it only compiles a Keyboard3 file and flattens the touch
 * layers into rows of plain keys. k3lp is still beta and currently only used by the debug layout
 * sandbox and the unit tests, see `app/build.gradle.kts`.
 */
object Keyboard3LayoutParser {

    suspend fun parse(content: String, sourceName: String): Keyboard3ParseResult =
        withContext(Dispatchers.Default) {
            val ref = object : SourceFileRef {
                override fun toString() = sourceName
            }
            when (val result = compile(TextSourceFile(ref, content))) {
                is K3CompileResult.Success -> Keyboard3ParseResult.Success(
                    layers = result.model.touchLayers(),
                    reports = result.reports.map { "${it.level} ${it.message}" },
                )
                is K3CompileResult.Failure -> Keyboard3ParseResult.Failure(
                    error = result.error.message ?: result.error::class.simpleName.orEmpty(),
                    reports = result.reports.map { "${it.level} ${it.message}" },
                )
            }
        }

    @OptIn(WillRequireMigrationToRichErrors::class)
    private suspend fun compile(source: TextSourceFile): K3CompileResult = source.compileToModel()

    /** Touch layers for the smallest device width, which is the base set of layers. */
    private fun K3Model.touchLayers(): List<Keyboard3Layer> {
        val deviceLayers = layersByForm.touch.minByOrNull { it.minDeviceWidth } ?: return emptyList()
        return deviceLayers.toLayers(this)
    }

    private fun K3TouchLayers.toLayers(model: K3Model) = layers.map { (layerId, layer) ->
        Keyboard3Layer(
            id = layerId.value,
            rows = layer.rows.map { row -> row.map { model.key(it) } },
        )
    }

    private fun K3Model.key(keyId: K3KeyId): Keyboard3Key {
        val key = keys.byKeyId[keyId]
            ?: return Keyboard3Key(keyId.value, null, null, null, 1f, false, true, emptyList())
        val output = key.output
        return Keyboard3Key(
            id = keyId.value,
            output = (output as? K3String)?.toText(),
            action = (output as? K3Descriptor)?.toString(),
            layerTarget = key.layerId?.value,
            width = key.width.toFloat(),
            stretch = key.stretch,
            isGap = key.gap,
            longPressIds = key.longPressKeyIds?.map { it.value }.orEmpty(),
        )
    }
}
