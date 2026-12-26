package it.mz.client.core

import kotlin.test.*

class HomeCommunityTest {
    private val header="""<header><div class="tools"><a id="inbox" data-csrf="synthetic"></a><a class="login" href="/account"><span>fixture</span><b data-balance>0</b></a></div></header>"""
    private val story="""<article class="story" id="i20"><div class="score"><b>2</b></div><div class="story-main"><a class="headline" href="/item/20">Home ranking</a></div></article>"""
    private fun row(id:Int,community:String="/s/fixture",target:String="/item/$id",discussion:String="$target#comments")="""<li><a class="community-label" href="$community">s/fixture</a><a class="headline" href="$target">Synthetic $id</a><time>2h</time><a class="community-count" aria-label="3 comments" href="$discussion"><span>3</span></a></li>"""
    private fun html(rows:String,signed:Boolean=true)= (if(signed)header else "")+"""<main id="main">$story<div class="home-end"><div class="pager"><a href="/?before=20">More →</a></div><details id="from-communities" open><summary>From your communities</summary><a class="from-all" href="/following">See all</a><ul>$rows</ul></details></div></main>"""
    @Test fun actualCommunityRowsStaySeparateAndDoNotContaminateRankingOrPagination() {
        val feed=HtmlParser.page(html(row(21)+row(22)+row(21)),"/") as FeedPage
        assertEquals(listOf(20L),feed.items.map{it.id});assertEquals("/?before=20",feed.next)
        assertEquals(listOf(CommunityStory("s/fixture","/s/fixture","Synthetic 21","/item/21","2h",3),CommunityStory("s/fixture","/s/fixture","Synthetic 22","/item/22","2h",3)),feed.communityStories)
    }
    @Test fun onlyActualAuthorizedHomeSectionAndCanonicalReadLinksAreAccepted() {
        val rows=row(21,"https://foreign.invalid/s/foo")+row(22,target="https://foreign.invalid/item/22")+row(23,discussion="/item/99#comments")+row(24,target="/item/24?show=new")
        val feed=HtmlParser.page(html(rows),"/") as FeedPage
        assertEquals(listOf(CommunityStory("s/fixture","/s/fixture","Synthetic 23","/item/23","2h",null)),feed.communityStories)
        assertTrue((HtmlParser.page(html(row(21),false),"/") as FeedPage).communityStories.isEmpty())
        assertTrue((HtmlParser.page(html(row(21)),"/new") as FeedPage).communityStories.isEmpty())
    }
    @Test fun communitySearchMatchesActualDirectoryPrefixLimit() {
        assertEquals("/communities?q="+"a".repeat(23),Routes.communitySearch("a".repeat(70)))
        assertEquals("/search?q="+"a".repeat(259),Routes.search("a".repeat(300)))
    }
}
