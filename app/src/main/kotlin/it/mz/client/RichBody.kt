package it.mz.client

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.mz.client.core.RichBlock

/** Native pre-wrap: Text receives the exact original characters, including
 * internal/trailing newlines and space around links. Blocks retain semantic
 * styling without rendering HTML or launching a web runtime. */
@Composable internal fun RichBody(blocks:List<RichBlock>,link:(String)->Unit,modifier:Modifier=Modifier,compact:Boolean=false,detail:Boolean=false,interactiveLinks:Boolean=true) {
    val colors=MaterialTheme.colorScheme
    Column(modifier,verticalArrangement=Arrangement.spacedBy(if(detail)0.dp else if(compact)4.dp else 8.dp)) {
        for(block in blocks) {
            if(block.kind==RichBlock.Kind.Rule) {
                HorizontalDivider(Modifier.padding(vertical=8.dp),color=colors.outline)
                continue
            }
            val annotated=buildAnnotatedString {
                for(span in block.spans) {
                    val style=SpanStyle(fontWeight=if(span.bold)FontWeight.Bold else null,fontStyle=if(span.italic)FontStyle.Italic else null,
                        fontFamily=if(span.code)FontFamily.Monospace else null,background=if(span.code&&block.kind!=RichBlock.Kind.Code)colors.surfaceVariant else androidx.compose.ui.graphics.Color.Unspecified)
                    val url=span.url
                    if(url!=null&&interactiveLinks)withLink(LinkAnnotation.Clickable(url,TextLinkStyles(style=SpanStyle(color=colors.primary,textDecoration=TextDecoration.Underline)),linkInteractionListener={link(url)})){withStyle(style){append(span.text)}}
                    else withStyle(if(url!=null)style.copy(color=colors.primary,textDecoration=TextDecoration.Underline)else style){append(span.text)}
                }
            }
            val quoted=block.kind==RichBlock.Kind.Quote||block.quoteDepth>0
            val indent=block.indent.coerceIn(0,6)*14+(block.quoteDepth-1).coerceIn(0,3)*8
            val wrapper=Modifier.fillMaxWidth().padding(start=indent.dp).then(if(quoted)Modifier.background(colors.surfaceVariant).drawBehind {
                drawRect(colors.outline,Offset.Zero,Size(2.dp.toPx(),size.height))
            }.padding(start=9.dp,end=5.dp,top=2.dp,bottom=2.dp)else Modifier)
            if(block.kind==RichBlock.Kind.Code) {
                Box(wrapper.padding(vertical=if(detail)5.dp else 0.dp)) {
                    Text(annotated,Modifier.fillMaxWidth().background(colors.surfaceVariant).horizontalScroll(rememberScrollState()).padding(8.dp),
                        fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=18.sp,softWrap=false,color=colors.onSurface)
                }
            } else {
                val heading=block.kind==RichBlock.Kind.Heading
                val style=if(detail)TextStyle(fontSize=if(heading&&block.headingLevel in 1..2)19.sp else if(heading)18.sp else 16.sp,
                    lineHeight=if(heading&&block.headingLevel in 1..2)25.sp else 24.sp)
                    else if(compact)MaterialTheme.typography.bodyMedium.copy(fontSize=if(heading)18.sp else 16.sp,lineHeight=24.sp)
                    else if(heading)MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium
                Text(annotated,wrapper.then(if(detail&&heading)Modifier.padding(top=6.dp,bottom=3.dp)else Modifier),style=style,
                    fontWeight=if(heading)FontWeight.Bold else FontWeight.Normal,color=if(quoted)colors.onSurfaceVariant else colors.onSurface)
            }
        }
    }
}
