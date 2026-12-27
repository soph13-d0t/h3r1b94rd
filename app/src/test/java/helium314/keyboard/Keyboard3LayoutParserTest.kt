package helium314.keyboard

import helium314.keyboard.keyboard.internal.k3lp.Keyboard3LayoutParser
import helium314.keyboard.keyboard.internal.k3lp.Keyboard3ParseResult
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class Keyboard3LayoutParserTest {
    private val sampleFile = listOf(
        "src/main/assets/layouts/k3lp/en-qwerty.xml",
        "app/src/main/assets/layouts/k3lp/en-qwerty.xml",
    ).map(::File).firstOrNull { it.isFile }
        ?: error("sample Keyboard3 layout not found from ${File(".").absolutePath}")

    @Test
    fun parsesLayersAndKeys() = runBlocking {
        val result = Keyboard3LayoutParser.parse(sampleFile.readText(), sampleFile.name)
        assertIs<Keyboard3ParseResult.Success>(result, "parsing failed: $result")

        val base = result.layers.single { it.id == "base" }
        assertEquals(4, base.rows.size)
        assertEquals(
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
            base.rows[0].map { it.label },
        )
        assertEquals(
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
            base.rows[1].map { it.label },
        )

        val thirdRow = base.rows[2]
        assertEquals("z", thirdRow[1].label)
        val backspace = thirdRow.last()
        assertEquals("bksp", backspace.id)
        assertEquals("@k3:action/backspace", backspace.action)
        assertEquals(null, backspace.output)

        val bottomRow = base.rows[3]
        assertTrue(bottomRow[0].isGap)
        val space = bottomRow.single { it.id == "space" }
        assertEquals(" ", space.output)
        assertTrue(space.stretch)
        assertEquals(1.5f, bottomRow.single { it.id == "enter" }.width)

        assertEquals(listOf("eacute", "edieresis"), base.rows[0][2].longPressIds)

        val shift = result.layers.single { it.id == "shift" }
        assertEquals("Q", shift.rows[0][0].label)
        assertEquals("base", shift.rows[2].first().layerTarget)
        assertEquals(1.5f, shift.rows[2].first().width)
    }
}
