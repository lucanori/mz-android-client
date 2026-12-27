package it.mz.client.core

import kotlin.test.*

class ProfileWebsiteTest {
    private fun profile(body:String):Profile {
        val html="""<main id="main"><div class="bar profile"><div><h1><span>fixture</span></h1>$body</div></div><div class="empty">Nothing here yet.</div></main>"""
        return (HtmlParser.page(html,"/u/fixture") as FeedPage).profile!!
    }
    private fun website(href:String,label:String="example.org/studio")="""<a href="$href" dir="ltr" rel="ugc nofollow noopener noreferrer"><svg aria-hidden="true"><path d="M1 1"/></svg>$label</a>"""

    @Test fun exactPublicProfileParagraphAndAnchorRemainSeparate() {
        val p=profile("""<div class="bio"><p dir="auto">First line
Second line<br>Third &amp; final</p>${website("https://example.org/studio?q=1#about")}</div>""")
        assertEquals("First line\nSecond line\nThird & final",p.description)
        assertEquals(ProfileWebsite("https://example.org/studio?q=1#about","example.org/studio"),p.website)
        assertFalse(p.description.orEmpty().contains("example.org"))
        val websiteOnly=profile("<div class='bio'>${website("https://example.org")}</div>")
        assertNull(websiteOnly.description);assertEquals(ProfileWebsite("https://example.org/","example.org"),websiteOnly.website)
        val bioOnly=profile("<div class='bio'><p>Text mentioning https://example.org deliberately.</p></div>")
        assertEquals("Text mentioning https://example.org deliberately.",bioOnly.description);assertNull(bioOnly.website)
        assertEquals(Profile("fixture",null,null),profile(""))
    }

    @Test fun unsafeMalformedAndAmbiguousWebsiteFieldsNeverBecomeLinksOrBio() {
        for(raw in listOf("javascript:alert(1)","data:text/html,test","intent://example.org","file:///test","//example.org","/u/fixture","https:example.org","https://","https://example.org:0","https://example.org:99999","https://example.org:","https://user:pass@example.org","https://user@example.org","https://example.org\\evil","https://example.org/a b","https://example.org/%zz")) {
            assertNull(Routes.profileWebsite(raw),raw)
            val p=profile("<div class='bio'><p>Safe bio</p>${website(raw,"Misleading label")}</div>")
            assertEquals("Safe bio",p.description,raw);assertNull(p.website,raw)
        }
        val ambiguous=profile("<div class='bio'><p>Safe bio</p>${website("https://example.org")}${website("https://other.invalid")}</div>")
        assertEquals("Safe bio",ambiguous.description);assertNull(ambiguous.website)
        assertNull(profile("<div class='bio'><p>Safe bio</p><div>${website("https://example.org")}</div></div>").website)
    }

    @Test fun displayedWebsiteLabelAlwaysMatchesTheActualDestination() {
        val misleading=profile("<div class='bio'>${website("https://EXAMPLE.org/studio?private=1#anchor","different.invalid")}</div>")
        assertEquals(ProfileWebsite("https://example.org/studio?private=1#anchor","example.org/studio"),misleading.website)
        assertEquals(ProfileWebsite("http://example.org/path","example.org/path"),Routes.profileWebsite("http://example.org/path"))
        val longPath="/"+"a".repeat(50)
        assertEquals(ProfileWebsite("https://example.org$longPath","example.org/"+"a".repeat(33)+"…"),Routes.profileWebsite("https://example.org$longPath"))
    }
}
