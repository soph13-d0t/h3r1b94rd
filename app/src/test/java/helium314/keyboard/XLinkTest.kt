package helium314.keyboard

import androidx.test.core.app.ApplicationProvider
import helium314.keyboard.latin.App
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.common.Links
import helium314.keyboard.latin.common.LocaleUtils.constructLocale
import helium314.keyboard.latin.dictionary.getKnownDictionariesForLocale
import org.junit.Assume
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class XLinkTest { // Without the X, SubtypeTests fail with ClassCastException. WTF?
    private companion object {
        const val UNREACHABLE = -1
    }

    @Test fun knownDictionaries() {
        if (BuildConfig.BUILD_TYPE == "runTests") return // don't spam requests to Codeberg on every PR update
        val context = ApplicationProvider.getApplicationContext<App>()
        val urls = mutableSetOf<String>()
        context.assets.open("dictionaries_in_dict_repo.txt").reader().readLines().forEach { line ->
            getKnownDictionariesForLocale(line.split(",")[1].constructLocale(), context).forEach {
                urls.add(it.second)
            }
        }
        // can't check everything at once, this will trigger some rate limit
        val typeToCheck = listOf("/dictionaries_experimental/", "/emoji_cldr_signal_dictionaries/", "/dictionaries/").random()
        urls.forEach {
            if (it.contains(typeToCheck))
            checkLink(it)
        }
    }

    @Test fun readmeLinks() {
        val file = File("../README.md")
        val linkRegex = "(?:https?:\\/\\/.)?(?:www\\.)?[-a-zA-Z0-9@%._\\+~#=]{2,256}\\.[a-z]{2,6}\\b(?:[-a-zA-Z0-9@:%_\\+.~#?&\\/\\/=]*)".toRegex()
        val links = linkRegex.findAll(file.readText())
        links.forEach {
            if (it.value.contains("heli", true))
                checkLink(it.value.trim('.'))
        }
    }

    @Test fun layoutsLinks() {
        val file = File("../layouts.md")
        val linkRegex = "(?:https?:\\/\\/.)?(?:www\\.)?[-a-zA-Z0-9@%._\\+~#=]{2,256}\\.[a-z]{2,6}\\b(?:[-a-zA-Z0-9@:%_\\+.~#?&\\/\\/=]*)".toRegex()
        val links = linkRegex.findAll(file.readText())
        links.forEach {
            if (it.value.contains("heli", true))
                checkLink(it.value)
        }
    }

    @Test fun layoutsLinksInternal() {
        val file = File("../layouts.md")
        val internalLinkRegex = "app/src/\\b(?:[-a-zA-Z0-9@:%_\\+.~#?&\\/\\/=]*)".toRegex()
        val links = internalLinkRegex.findAll(file.readText())
        links.forEach {
            checkLink(it.value.replace("app/src", Links.GITHUB + "/blob/main/app/src"))
        }
    }

    @Test fun otherLinks() {
        listOf(Links.LICENSE, Links.LAYOUT_WIKI_URL, Links.WIKI_URL, Links.CUSTOM_LAYOUTS, Links.CUSTOM_COLORS).forEach {
            checkLink(it)
        }
    }

    private fun checkLink(link: String) {
        if (link.contains("wiki/"))
            return checkWikiLink(link)
        val responseCode = requestWithRetries(link)
        if (responseCode != 200)
            println("error checking $link ($responseCode)")
        if (responseCode == UNREACHABLE || responseCode >= 500)
            skipUnreachable(link, responseCode)
        assertTrue(
            responseCode == 200 || responseCode == 403 || responseCode == 429,
            "unexpected status $responseCode for $link",
        )
    }

    /** Transient gateway errors and timeouts are retried, hosts are not always reachable on the first try. */
    private fun requestWithRetries(link: String, attempts: Int = 3): Int {
        var responseCode = UNREACHABLE
        repeat(attempts) { attempt ->
            responseCode = try {
                val connection = URL(link).openConnection() as HttpURLConnection
                connection.requestMethod = "HEAD"
                // reddit & co. reject the default user agent and rate limit CI runners
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; link check)")
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.responseCode
            } catch (e: java.io.IOException) {
                println("error checking $link (${e.javaClass.simpleName})")
                UNREACHABLE
            }
            if (responseCode != UNREACHABLE && responseCode < 500) return responseCode
            if (attempt < attempts - 1) Thread.sleep(2_000L * (attempt + 1))
        }
        return responseCode
    }

    /** A host that is down says nothing about the link itself, so don't fail the build for it. */
    private fun skipUnreachable(link: String, responseCode: Int) {
        Assume.assumeTrue("could not check $link (status $responseCode)", false)
    }

    private fun checkWikiLink(link: String) {
        val connection = URL(link).openConnection() as HttpURLConnection
        val responseCode = try {
            connection.responseCode
        } catch (e: java.io.IOException) {
            println("error checking wiki $link (${e.javaClass.simpleName})")
            UNREACHABLE
        }
        if (responseCode != 200)
            println("error checking $link ($responseCode)")
        if (responseCode == UNREACHABLE || responseCode >= 500)
            skipUnreachable(link, responseCode)
        assertEquals(200, responseCode)
        val text = connection.getInputStream().reader().readText()
        if ("Create new page" in text)
            println("error checking wiki $link")
        assert("Create new page" !in text)
    }
}
