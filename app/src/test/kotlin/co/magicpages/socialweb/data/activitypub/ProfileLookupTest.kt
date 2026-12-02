package co.magicpages.socialweb.data.activitypub

import co.magicpages.socialweb.data.account.Credential
import co.magicpages.socialweb.data.account.GhostSite
import co.magicpages.socialweb.data.ghost.GhostAdminClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Opening profiles from links, and handles Ghost sent without a domain. */
class ProfileLookupTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }
    private val requests = mutableListOf<HttpRequestData>()
    private val credential = Credential.Session(mapOf("ghost-admin-api-session" to "abc"))

    // Resolved handles are kept per site, so each test has a site of its own.
    private val site = GhostSite(
        title = "Example",
        siteUrl = "https://${java.util.UUID.randomUUID()}.example/",
        adminApiUrl = "https://example.com/ghost/api/admin/",
        version = "6.78",
    )

    /** A client whose search gives [searchResults] and whose service knows [accounts], by handle. */
    private fun client(searchResults: List<String> = emptyList(), accounts: Map<String, String>): ActivityPubClient {
        val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData = { request ->
            requests += request
            val path = request.url.encodedPath
            when {
                path.endsWith("/identities/") -> respond("""{"identities":[{"token":"jwt"}]}""", HttpStatusCode.OK)
                path.endsWith("/v1/actions/search") -> respond("""{"accounts":[${searchResults.joinToString(",")}]}""", HttpStatusCode.OK)
                "/v1/posts/" in path -> respond("""{"posts":[],"next":null}""", HttpStatusCode.OK)
                else -> {
                    val handle = java.net.URLDecoder.decode(path.substringAfter("/v1/account/", ""), "UTF-8")
                    accounts[handle]?.let { respond(it, HttpStatusCode.OK) } ?: respond("{}", HttpStatusCode.NotFound)
                }
            }
        }
        val http = HttpClient(MockEngine(handler)) { expectSuccess = false }
        return ActivityPubClient(http, json, GhostAdminClient(http, json))
    }

    private fun account(handle: String, apId: String, url: String) =
        """{"id":"$apId","apId":"$apId","name":"Someone","handle":"$handle","url":"$url"}"""

    private val searches get() = requests.filter { it.url.encodedPath.endsWith("/v1/actions/search") }

    private val accountPaths get() = requests.map { it.url.encodedPath }.filter { "/v1/account/" in it }

    @Test
    fun `a page that names its handle is not searched for`() = runTest {
        val kornel = account("@kornel@mastodon.social", "https://mastodon.social/users/kornel", "https://mastodon.social/@kornel")
        val ap = client(accounts = mapOf("@kornel@mastodon.social" to kornel))

        val found = ap.profileAt(site, credential, "https://mastodon.social/@kornel")

        assertEquals("@kornel@mastodon.social", found?.handle)
        assertEquals(0, searches.size)
    }

    @Test
    fun `a Ghost site's home page is found by search`() = runTest {
        val ghost = account("@index@jannis.io", "https://www.jannis.io/.ghost/activitypub/users/index", "https://www.jannis.io/")
        val result = """{"id":"42","name":"Jannis","handle":"@index@jannis.io"}"""
        val ap = client(searchResults = listOf(result), accounts = mapOf("@index@jannis.io" to ghost))

        assertEquals("@index@jannis.io", ap.profileAt(site, credential, "https://www.jannis.io")?.handle)
    }

    @Test
    fun `another account on the same domain is not taken for the page`() = runTest {
        // The service knows one account on pixelfed.social, so its search gives that one for any address there.
        val alice = account("@alice@pixelfed.social", "https://pixelfed.social/users/alice", "https://pixelfed.social/alice")
        val dansup = account("@dansup@pixelfed.social", "https://pixelfed.social/users/dansup", "https://pixelfed.social/dansup")
        val result = """{"id":"7","name":"Alice","handle":"@alice@pixelfed.social"}"""
        val ap = client(searchResults = listOf(result), accounts = mapOf("@alice@pixelfed.social" to alice, "@dansup@pixelfed.social" to dansup))

        assertEquals("@dansup@pixelfed.social", ap.profileAt(site, credential, "https://pixelfed.social/dansup")?.handle)
    }

    @Test
    fun `an article of a Ghost site is not a profile`() = runTest {
        val ghost = account("@index@jannis.io", "https://www.jannis.io/.ghost/activitypub/users/index", "https://www.jannis.io/")
        val result = """{"id":"42","name":"Jannis","handle":"@index@jannis.io"}"""
        val ap = client(searchResults = listOf(result), accounts = mapOf("@index@jannis.io" to ghost))

        assertNull(ap.profileAt(site, credential, "https://www.jannis.io/some-article/"))
    }

    @Test
    fun `a searched web address is fully encoded`() = runTest {
        // A plain `://` in the query gets the search turned away (403 ROLE_MISSING) before the service sees it.
        val ap = client(accounts = emptyMap())

        ap.profileAt(site, credential, "https://www.jannis.io/")

        assertEquals("query=https%3A%2F%2Fwww.jannis.io%2F", searches.first().url.encodedQuery)
    }

    private val relay = """{"id":"https://relay.fedi.buzz/tag/ghost","name":"#ghost","handle":"@tag-ghost@relay.fedi.buzz","followedByMe":true}"""
    private val relayProfile = account("@tag-ghost@relay.fedi.buzz", "https://relay.fedi.buzz/tag/ghost", "https://relay.fedi.buzz/tag/ghost")

    @Test
    fun `a handle with an unknown domain is looked up through search`() = runTest {
        val ap = client(searchResults = listOf(relay), accounts = mapOf("@tag-ghost@relay.fedi.buzz" to relayProfile))

        val found = ap.profile(site, credential, "@tag-ghost@unknown")

        assertEquals("@tag-ghost@relay.fedi.buzz", found.handle)
        assertEquals("query=%40tag-ghost", searches.single().url.encodedQuery)
    }

    @Test
    fun `a resolved handle is remembered`() = runTest {
        val ap = client(searchResults = listOf(relay), accounts = mapOf("@tag-ghost@relay.fedi.buzz" to relayProfile))

        ap.profile(site, credential, "@tag-ghost@unknown")
        ap.postsBy(site, credential, "@tag-ghost@unknown")

        assertEquals(1, searches.size)
        assertEquals(true, requests.last().url.encodedPath.endsWith("/v1/posts/@tag-ghost@relay.fedi.buzz") || requests.last().url.encodedPath.endsWith("/v1/posts/%40tag-ghost%40relay.fedi.buzz"))
    }

    @Test
    fun `complete handles and me are never searched for`() = runTest {
        val own = account("@index@example.com", "https://example.com/users/index", "https://example.com/")
        val ap = client(accounts = mapOf("@index@example.com" to own, "me" to own))

        ap.profile(site, credential, "@index@example.com")
        ap.profile(site, credential, "me")

        assertFalse(requests.any { it.url.encodedPath.endsWith("/v1/actions/search") })
        assertEquals(2, accountPaths.size)
    }
}
