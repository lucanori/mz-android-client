package it.mz.client.core

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import java.util.UUID

/** The site's real Home chat terms and cursor-based sync protocol. */
data class ChatTerms(val actor:String,val csrf:String,val joinCost:Int,val hours:Int,val included:Int,val limit:Int,val longCost:Int)
data class ChatLine(val id:String,val name:String,val text:String,val body:List<RichBlock>,val counts:List<Int>,val mine:String?,
    val change:Boolean,val removed:Boolean)
data class ChatPage(val now:Long,val passUntil:Long,val balance:Int?,val active:Int,val cursor:String,val first:String,val revision:String,
    val oldest:String,val more:Boolean,val reset:Boolean,val lines:List<ChatLine>,val avatars:Map<String,PixelAvatar>,val muted:Set<String>?)

sealed interface ChatAction {
    data object Read:ChatAction
    data object Older:ChatAction
    data class Join(val cost:Int):ChatAction
    data class Send(val text:String,val cost:Int?=null,val nonce:String?=null):ChatAction
    fun fields():List<Pair<String,String>> = when(this) {
        Read -> listOf("op" to "read")
        Older -> listOf("op" to "older")
        is Join -> listOf("op" to "join","cost" to cost.toString())
        is Send -> listOf("op" to "send","text" to text,"refs" to "") + if(cost!=null)listOf("cost" to cost.toString(),"nonce" to requireNotNull(nonce)) else emptyList()
    }
}
object ChatText {
    private fun blank(c:Int)=Character.isWhitespace(c)||Character.isSpaceChar(c)||c==0x85||Character.getType(c)==Character.FORMAT.toInt()||c==0x2800||c==0x3164
    private fun space(c:Int)=Character.isWhitespace(c)||Character.isSpaceChar(c)||c==0x85
    fun normalized(text:String)=text.replace("\r\n","\n").trim('\n')
    fun valid(text:String,limit:Int):Boolean {
        val n=normalized(text)
        if(n.isEmpty()||n.codePointCount(0,n.length)>limit)return false
        if(n.codePoints().anyMatch { it in 0xD800..0xDFFF || (Character.isISOControl(it)&&it!=10&&it!=9) })return false
        return n.codePoints().anyMatch { !blank(it) }
    }
    /** Matches server compactChatText/longChatText: Unicode scalar count after whitespace
     * normalization and at most three nonempty lines, independent of screen width. */
    fun long(text:String,included:Int):Boolean {
        val scalars=normalized(text).codePoints().toArray()
        val first=scalars.indexOfFirst{!space(it)}
        if(first<0)return false
        val last=scalars.indexOfLast{!space(it)}
        val value=String(scalars,first,last-first+1).replace('\u2028','\n').replace('\u2029','\n')
        var visible=0;var length=0;var gap=false
        for(line in value.split('\n')) {
            if(line.codePoints().allMatch(::blank)) {gap=visible>0;continue}
            length+=(if(visible>0)1 else 0)+(if(gap)1 else 0)+line.codePointCount(0,line.length)
            visible++;gap=false
        }
        return visible>3||length>included
    }
    fun nonce()=UUID.randomUUID().toString().replace("-","")
}

object ChatProtocol {
    private val idPattern=Regex("^[0-9]{1,15}-[0-9]{1,9}$")
    private val username=Regex("^[a-zA-Z0-9][a-zA-Z0-9_]{2,15}$")
    private val nonce=Regex("^[a-f0-9]{32}$")
    fun id(value:String)=idPattern.matches(value)
    fun revision(value:String)=value.length<=512&&value.none{it.code<32}
    fun compare(left:String,right:String):Int {
        val a=left.substringBefore('-').toLong().compareTo(right.substringBefore('-').toLong())
        return if(a!=0)a else left.substringAfter('-').toLong().compareTo(right.substringAfter('-').toLong())
    }
    fun terms(html:String,expectedActor:String):ChatTerms {
        val viewer=HtmlParser.viewer(html) ?: throw SiteException(401,"Sign in to join Home chat.")
        if(!viewer.name.equals(expectedActor,true))throw SiteException(401,"Chat account changed. Sign in again.")
        val doc=Jsoup.parse(html,Routes.SITE)
        val room=doc.select("section#chat[data-csrf]").singleOrNull()?:throw ProtocolException("Home chat is unavailable or posting rules must be accepted on the website.")
        val csrf=room.attr("data-csrf")
        if(csrf!=viewer.csrf||csrf.isBlank()||csrf.length>512||csrf.any{it.isWhitespace()||it.code<32})throw ProtocolException("Unrecognized chat session.")
        val cost=doc.select("#join-yes[value]").singleOrNull()?.attr("value")?.toIntOrNull()
        val hours=doc.select("#join-title").singleOrNull()?.text()?.let{Regex("Join Home chat for ([0-9]+) hours\\?").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}
        val included=room.select("#draft[data-included-chars]").singleOrNull()?.attr("data-included-chars")?.toIntOrNull()
        val limit=room.select("#draft[maxlength]").singleOrNull()?.attr("maxlength")?.toIntOrNull()
        val longCost=doc.select("#price-title").singleOrNull()?.text()?.let{Regex("Send this message for ([0-9]+) streetcred\\?").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}
        if(cost!=1||hours!=8||included==null||included !in 1..1600||limit!=1600||longCost!=3)
            throw ProtocolException("Chat prices or rules changed. Open the website before sending.")
        return ChatTerms(viewer.name,csrf,cost,hours,included,limit,longCost)
    }
    fun validate(terms:ChatTerms,action:ChatAction,cursor:String,rev:String) {
        require(cursor.isEmpty()||id(cursor));require(revision(rev))
        if(action==ChatAction.Older)require(cursor.isNotEmpty())
        when(action){
            is ChatAction.Join -> require(action.cost==terms.joinCost)
            is ChatAction.Send -> {
                require(ChatText.valid(action.text,terms.limit)){"Write a visible message of up to ${terms.limit} characters."}
                val paid=ChatText.long(action.text,terms.included)
                require(if(paid)action.cost==terms.longCost&&action.nonce?.let(nonce::matches)==true else action.cost==null&&action.nonce==null){"Confirm the current chat price."}
            }
            else -> Unit
        }
    }
    fun parse(body:String):ChatPage = try {
        val j=Json.parseToJsonElement(body).jsonObject
        fun s(k:String)=j.getValue(k).jsonPrimitive.content.also{require(it.length<=512)}
        fun l(k:String)=j.getValue(k).jsonPrimitive.long.also{require(it>=0)}
        fun b(k:String)=j[k]?.jsonPrimitive?.booleanOrNull?:false
        fun a(key:String)=if(j[key]==null||j[key]==JsonNull)emptyList()else j.getValue(key).jsonArray
        val cursor=s("Cursor");val first=s("First");val oldest=s("Oldest");val revision=s("Revision")
        require(listOf(cursor,first,oldest).all{it.isEmpty()||id(it)}&&ChatProtocol.revision(revision))
        val active=l("Active");require(active<=Int.MAX_VALUE)
        val rows=a("Lines");require(rows.size<=1000)
        val lines=rows.map{element->
            val row=element.jsonObject
            fun rs(key:String)=row[key]?.jsonPrimitive?.contentOrNull.orEmpty()
            fun rb(key:String)=row[key]?.jsonPrimitive?.booleanOrNull?:false
            val rid=rs("ID");val name=rs("Name");val change=rb("Change");val removed=rb("Removed")||name.isEmpty()
            require(id(rid)&&name.length<=16&&(name.isEmpty()||username.matches(name)))
            val text=if(removed||change)"" else rs("Text")
            require(text.codePointCount(0,text.length)<=1600)
            val counts=row.getValue("Counts").jsonArray.map{it.jsonPrimitive.int.also{n->require(n>=0)}};require(counts.size==6)
            val rich=if(removed||change)emptyList()else rs("HTML").takeIf{it.isNotBlank()}?.let{html->
                require(html.length<=64_000)
                HtmlParser.rich(Jsoup.parseBodyFragment(html).body(),"/chat")
            }?:listOf(RichBlock(listOf(RichSpan(text))))
            ChatLine(rid,if(removed)"" else name,text,rich,if(removed)List(6){0}else counts,
                rs("Mine").takeIf{it in setOf("love","fun","insightful","thanks","wtf","sad")},change,removed)
        }
        val avatars=(j["Avatars"]?.takeUnless{it==JsonNull}?.jsonObject?:emptyMap()).mapNotNull{(name,v)->
            if(!username.matches(name)||v.jsonPrimitive.content.length>65_536)null else HtmlParser.pixelAvatar(v.jsonPrimitive.content)?.let{name to it}
        }.toMap()
        val muted=if(j["Muted"]==null||j["Muted"]==JsonNull)null else a("Muted").map{it.jsonPrimitive.content.also{v->require(username.matches(v))}}.toSet().also{require(it.size<=256)}
        ChatPage(l("Now"),l("PassUntil"),j["Balance"]?.takeUnless{it==JsonNull}?.jsonPrimitive?.intOrNull,active.toInt(),cursor,first,revision,oldest,b("More"),b("Reset"),lines,avatars,muted)
    } catch(e:Exception) {throw ProtocolException("Chat response changed or is invalid. Reload to reconnect.") }
}

/** Current authorized transcript, bounded to the server's 1,000-row window. */
data class ChatLog(val lines:List<ChatLine> = emptyList(),val avatars:Map<String,PixelAvatar> = emptyMap(),val cursor:String="",val older:String="",
    val revision:String="",val muted:Set<String> = emptySet(),val now:Long=0,val passUntil:Long=0,val active:Int=0,val balance:Int?=null) {
    val participating get()=passUntil>now
    fun apply(page:ChatPage,action:ChatAction):ChatLog {
        val initial=page.reset||cursor.isEmpty()
        val newMuted=page.muted?:muted
        val map=(if(page.reset)emptyList()else lines).associateBy{it.id}.toMutableMap()
        for(line in page.lines) {
            if(line.removed)map[line.id]=line.copy(name="",text="",body=emptyList(),counts=List(6){0},mine=null)
            else if(line.change)map[line.id]?.takeUnless{it.removed}?.let{map[line.id]=it.copy(counts=line.counts,mine=line.mine)}
            else map[line.id]=line
        }
        val floor=page.oldest.takeIf{it.isNotEmpty()}
        val rows=map.values.filter{(floor==null||ChatProtocol.compare(it.id,floor)>=0)&&it.name !in newMuted}.sortedWith{a,b->ChatProtocol.compare(a.id,b.id)}.takeLast(1000)
        val names=rows.map{it.name}.toSet()
        val faces=((if(page.reset)emptyMap()else avatars)+page.avatars).filterKeys{it in names}
        val liveCursor=when{action==ChatAction.Older&&!page.reset->cursor;initial->page.first;else->page.cursor}
        val oldCursor=when{action==ChatAction.Older||initial->if(page.more)page.cursor else "";else->older}
        return ChatLog(rows,faces,liveCursor,oldCursor,page.revision,newMuted,page.now,page.passUntil,page.active,page.balance?:balance)
    }
}
