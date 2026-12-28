package it.mz.client.core

/** Values are the server's visible HTML representation, not an invented API. */
data class PixelAvatar(val argb: List<Int>) { init { require(argb.size == 256) } }
data class Author(val name: String, val path: String? = null, val avatar: PixelAvatar? = null, val moderator: Boolean = false)
data class HeaderCommunity(val name:String,val path:String)
data class Viewer(val name: String, val csrf: String, val balance: Int?, val avatar: PixelAvatar? = null,
    val unreadReplies:Boolean=false,val subscriptions:List<HeaderCommunity> = emptyList())
data class Controls(val up: Boolean = false, val downCost: Int? = null, val undo: Boolean = false, val canSave: Boolean = false, val saved: Boolean = false,
    val voted:VoteAction? = null,val loginUp:Boolean=false,val loginDown:Boolean=false,val loginSave:Boolean=false,val canReport:Boolean=false,
    val reactions:List<ReactionCount> = emptyList(),val reactionChoices:Set<VoteAction> = emptySet())
data class ReactionCount(val action:VoteAction,val count:Int,val mine:Boolean=false)
data class RichSpan(val text: String, val bold: Boolean = false, val italic: Boolean = false, val code: Boolean = false, val url: String? = null)
data class RichBlock(val spans: List<RichSpan>, val kind: Kind = Kind.Paragraph, val indent:Int=0,val quoteDepth:Int=0,val headingLevel:Int=0) {
    enum class Kind { Paragraph, Heading, Quote, Code, List, Rule }
    val plainText: String get() = spans.joinToString("") { it.text }
}
data class CommentTarget(val root: Long, val parent: Long)
/** Author edit permission comes from the current row's actual link, never its age. */
data class CommentEditTarget(val id:Long,val permalink:String)
data class CommentEditForm(val target:CommentEditTarget,val actor:String,val csrf:String,val version:Long,val text:String,val savedPreview:List<RichBlock>)
sealed interface Item {
    val id: Long
    val score: Int?
    val author: Author?
    val age: String
    val path: String?
    val controls: Controls
}
data class Story(
    override val id: Long, val title: String, override val score: Int?, override val author: Author?,
    override val age: String, override val path: String, val external: String?, val domain: String?,
    val commentCount: Int?, val community: String?, val pinned: Boolean, override val controls: Controls,
): Item

data class Comment(
    override val id: Long, override val score: Int?, override val author: Author?, override val age: String,
    override val path: String?, val parent: Long?, val depth: Int, val body: List<RichBlock>,
    val source: String?, val status: Status, override val controls: Controls, val reply: CommentTarget?,
    val parentLink:String?=null,val parentLabel:String?=null,val nextBranch:String?=null,val originalPoster:Boolean=false,val loginReply:Boolean=false,val sourceLink:String?=null,val edit:CommentEditTarget?=null,
): Item { enum class Status { Live, Deleted, Moderated, Unavailable } }

data class Community(val name: String, val path: String, val postCount: String?)
data class CommunityStory(val community:String,val communityPath:String,val title:String,val path:String,val age:String?,val commentCount:Int?)
data class ProfileWebsite(val url:String,val label:String)
data class Profile(val name: String, val description: String?, val avatar: PixelAvatar?,val website:ProfileWebsite?=null)
sealed interface Page { val path: String; val viewer: Viewer?; val message: String?; val chatAvailable:Boolean get()=false }
data class FeedPage(override val path: String, override val viewer: Viewer?, val items: List<Item>, val next: String?,
    override val message: String?, val title: String?, val profile: Profile? = null, val unreadIds: Set<Long> = emptySet(), override val chatAvailable:Boolean=false,val communityStories:List<CommunityStory> = emptyList()): Page
data class ThreadPage(override val path: String, override val viewer: Viewer?, val id: Long, val story: Story?,
    val body: List<RichBlock>, val comments: List<Comment>, val count: Int?, val reply: CommentTarget?,
    val closed: Boolean, override val message: String?, override val chatAvailable:Boolean=false): Page
data class DirectoryPage(override val path: String, override val viewer: Viewer?, val communities: List<Community>,
    val next: String?, override val message: String?, override val chatAvailable:Boolean=false): Page

enum class VoteAction(val value: String,val reactionLabel:String?=null) {
    Up("up"), Down("down"), Undo("undo"), Save("save"),
    Love("love","Love"), Fun("fun","Fun"), Insightful("insightful","Insightful"), Thanks("thanks","Thank you"), Wtf("wtf","WTF"), Sad("sad","Sad");
    companion object { val reactions=entries.filter{it.reactionLabel!=null} }
}
class ProtocolException(message: String): Exception(message)
class SiteException(val status: Int, message: String, val retryAfter: Int? = null, val hasRetryAfter:Boolean = retryAfter!=null): Exception(message)
