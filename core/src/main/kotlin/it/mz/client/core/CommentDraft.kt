package it.mz.client.core

/** Native, bounded, local preview of MZ's discussion formatting (upstream
 * format.go/preview.js, MIT). No HTML, image loads, remote preview or writes. */
object CommentDraft {
    private val inlineToken=Regex("""\\[\\*_+>`-]|`[^`]+`|\[[^\[\]]+\]\(https?://(?:[^\s<>"'`() ]|\([^\s<>"'`()]*\))++\)|https?://[^\s<>"'`]+|\*+|_+""")
    private val bullet=Regex("^( {0,3})[-*+][ \\t]+([^ \\t].*)$")
    private val word=Regex("[\\p{L}\\p{M}\\p{N}_]")
    fun normalized(text:String)=text.replace("\r\n","\n").replace('\r','\n').trim('\n')
    fun valid(text:String):Boolean = text.isNotBlank()&&text.codePointCount(0,text.length)<=4000&&text.codePoints().noneMatch{c ->
        (Character.isISOControl(c)&&c !in listOf(9,10,13))||c in 0xD800..0xDFFF||c in 0x202A..0x202E||c in 0x2066..0x2069||c in listOf(0x061C,0x200E,0x200F)
    }
    private fun validLink(url:String):String?=url.takeIf{valid(it)&&it.toByteArray(Charsets.UTF_8).size<=2048}?.let{Routes.profileWebsite(it)?.url}
    private fun spans(line:String,budget:IntArray):List<RichSpan> {
        val tokens=inlineToken.findAll(line).toList()
        val opens=mutableMapOf<String,Int>();val pairs=mutableMapOf<Int,Int>();val closers=mutableSetOf<Int>()
        for((i,t)in tokens.withIndex()) {
            val m=t.value;if(m !in setOf("*","_","**","***"))continue
            val before=line.getOrNull(t.range.first-1)?.toString().orEmpty();val after=line.getOrNull(t.range.last+1)?.toString().orEmpty()
            val start=opens[m]
            if(start!=null&&before.isNotEmpty()&&!before[0].isWhitespace()&&!word.matches(after)){
                pairs[start]=i;closers+=i;opens.entries.removeAll{it.value>=start}
            }else if(after.isNotEmpty()&&!word.matches(before)&&!after[0].isWhitespace())opens[m]=i
        }
        val result=mutableListOf<RichSpan>();val active=mutableListOf<Int>();var last=0
        fun append(value:String,code:Boolean=false,url:String?=null){if(value.isNotEmpty())result+=RichSpan(value,active.any{tokens[it].value.length>=2},active.any{tokens[it].value in setOf("*","_","***")},code,url)}
        for((i,t)in tokens.withIndex()) {
            append(line.substring(last,t.range.first));last=t.range.last+1
            val raw=t.value
            when {
                i in pairs->active+=i
                i in closers->active.removeAll{pairs[it]==i}
                raw.startsWith('\\')->append(raw.drop(1))
                raw.startsWith('`')->append(raw.drop(1).dropLast(1),code=true)
                raw.startsWith('*')||raw.startsWith('_')->append(raw)
                else->{
                    val cut=if(raw.startsWith('['))raw.indexOf("](")else -1
                    val href=if(cut<0)raw.trimEnd('.',',',';','!').let{v->var end=v.length;while(end>0&&v[end-1]==')'&&v.take(end).count{it==')'}>v.take(end).count{it=='('})end--;v.take(end)}else raw.substring(cut+2,raw.length-1)
                    val label=if(cut<0)href else raw.substring(1,cut)
                    val safe=if(budget[0]-- > 0)validLink(href)else null
                    if(safe!=null&&label.isNotBlank()){append(label,url=safe);if(cut<0)append(raw.drop(href.length))}else append(raw)
                }
            }
        }
        append(line.substring(last));return result
    }
    fun preview(raw:String):List<RichBlock> {
        if(raw.codePointCount(0,raw.length)>4000)return emptyList()
        val lines=normalized(raw).split('\n');val result=mutableListOf<RichBlock>();val paragraph=mutableListOf<RichSpan>();val budget=intArrayOf(16)
        fun flush(){if(paragraph.isNotEmpty()){result+=RichBlock(paragraph.toList());paragraph.clear()}}
        var i=0
        while(i<lines.size){
            val line=lines[i++];val marker=bullet.matchEntire(line)
            when {
                marker!=null->{flush();val indent=if(marker.groupValues[1].isEmpty())1 else 2;result+=RichBlock(listOf(RichSpan(if(indent==1)"• " else "◦ "))+spans(marker.groupValues[2],budget),RichBlock.Kind.List,indent)}
                line.startsWith("```")-> {flush();val code=if(line.length>=6&&line.endsWith("```"))line.substring(3,line.length-3)else {val codeLines=mutableListOf<String>();while(i<lines.size&&lines[i].trim()!="```")codeLines+=lines[i++];if(i<lines.size)i++;codeLines.joinToString("\n")};result+=RichBlock(listOf(RichSpan(code,code=true)),RichBlock.Kind.Code)}
                line.startsWith("    ")->{flush();val code=mutableListOf(line.drop(4));while(i<lines.size&&lines[i].startsWith("    "))code+=lines[i++].drop(4);result+=RichBlock(listOf(RichSpan(code.joinToString("\n"),code=true)),RichBlock.Kind.Code)}
                line.startsWith('>')->{flush();result+=RichBlock(spans(line.drop(1).trim(),budget),RichBlock.Kind.Quote,quoteDepth=1)}
                else->{if(paragraph.isNotEmpty())paragraph+=RichSpan("\n");paragraph+=spans(line,budget);if(paragraph.isEmpty())paragraph+=RichSpan("")}
            }
        }
        flush();return result
    }
}
