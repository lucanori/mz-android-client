@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package it.mz.client

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.mz.client.core.*

internal fun readerQuery(path:String)=runCatching{Uri.parse(Routes.SITE+path).getQueryParameter("q")}.getOrNull().orEmpty()
private val panelTitle=TextStyle(fontSize=22.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
private val panelHeading=TextStyle(fontSize=17.sp,lineHeight=23.sp,fontWeight=FontWeight.SemiBold)
private val panelBody=TextStyle(fontSize=16.sp,lineHeight=24.sp)
private val panelMeta=TextStyle(fontSize=13.sp,lineHeight=18.sp)

/** A native, single-row search matching the website's square field instead of
 * a tall floating-label Material control. No search until explicit submission. */
@Composable internal fun CompactSearchForm(path:String,directory:Boolean,go:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    val initial=remember(path){readerQuery(path)}
    val maxLength=if(directory)23 else 259
    var query by remember(path){mutableStateOf(initial.take(maxLength))}
    val submit={if(query.isNotBlank())go(if(directory)Routes.communitySearch(query)else Routes.search(query))}
    val hint=if(directory)"Name starts with…" else "Search by keyword"
    val label=if(directory)"Search all communities by name prefix" else "Search by title keyword, site or author"
    Row(Modifier.fillMaxWidth().then(if(directory)Modifier else Modifier.background(colors.surfaceVariant)).testTag("reader-search-form").padding(horizontal=14.dp,vertical=17.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        BasicTextField(query,{query=it.take(maxLength)},Modifier.weight(1f).heightIn(min=44.dp).testTag("reader-search-field").semantics{contentDescription=label},
            singleLine=true,textStyle=panelBody.copy(color=colors.onSurface),cursorBrush=SolidColor(colors.primary),
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search,autoCorrectEnabled=false),keyboardActions=KeyboardActions(onSearch={submit()}),
            decorationBox={inner->Box(Modifier.fillMaxWidth().heightIn(min=44.dp).background(colors.surface).border(1.dp,colors.outline,RectangleShape).padding(horizontal=9.dp,vertical=6.dp),contentAlignment=Alignment.CenterStart){
                if(query.isEmpty())Text(hint,style=panelBody,color=colors.onSurfaceVariant,maxLines=1)
                inner()
            }})
        Box(Modifier.heightIn(min=44.dp).clickable(enabled=query.isNotBlank(),role=Role.Button,onClick=submit).testTag("reader-search-submit"),contentAlignment=Alignment.Center) {
            Box(Modifier.background(colors.primary,RectangleShape).heightIn(min=36.dp).testTag("reader-search-submit-visual").padding(horizontal=11.dp,vertical=7.dp),contentAlignment=Alignment.Center){
                Text("Search",fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.SemiBold,color=colors.onPrimary)
            }
        }
    }
}

/** The web's initial empty search is an intentionally spacious, centered
 * instruction panel. Fit smaller windows without forcing a fixed tall block. */
@Composable internal fun EmptySearchHint(message:String?) {
    val colors=MaterialTheme.colorScheme
    val top=(LocalConfiguration.current.screenHeightDp*.16f).coerceIn(32f,104f).dp
    Column(Modifier.fillMaxWidth().testTag("reader-search-empty").padding(start=14.dp,end=14.dp,top=top,bottom=52.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Text(message?:"Enter a word from a story title, or try site:example.com or author:marta.",
            Modifier.widthIn(max=340.dp).testTag("reader-search-hint"),style=panelMeta.copy(fontSize=14.sp,lineHeight=20.sp,textAlign=TextAlign.Center),color=colors.onSurfaceVariant)
    }
}

@Composable internal fun DirectoryIntro(path:String,link:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start=14.dp,end=14.dp,top=17.dp).testTag("community-directory-intro"),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("Communities",style=panelTitle,color=colors.onSurface)
        if(readerQuery(path).isBlank()) {
            Text("Each community is completely separate from Home. Community stories never enter the Home ranking. Popular communities have at least one story in the past 7 days.",style=panelBody,color=colors.onSurface)
            Text("Subscribe to add a community to the Communities menu and see recent stories below the Home list.",style=panelBody,color=colors.onSurface)
            Text("Following →",Modifier.clickable(role=Role.Button){link("/following")}.padding(vertical=4.dp),style=panelMeta,color=colors.primary,fontWeight=FontWeight.SemiBold)
        }
    }
}
@Composable internal fun DirectoryHeading(query:String) {
    Text(if(query.isBlank())"Popular communities" else "Search results",Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp).testTag("community-directory-heading"),style=panelHeading,color=MaterialTheme.colorScheme.onSurface)
}
@Composable internal fun CommunityDirectoryRow(community:Community,link:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal=14.dp).clickable(role=Role.Button){link(community.path)}.heightIn(min=44.dp).testTag("community-directory-row-${community.path}").padding(horizontal=4.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Pixel(R.drawable.mz_community_folder,null,Modifier.size(24.dp,20.dp))
        Text(community.name,Modifier.weight(1f),fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,color=colors.primary)
        community.postCount?.let{Text(it,Modifier.background(colors.surfaceVariant).padding(horizontal=6.dp,vertical=3.dp),fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=colors.onSurface)}
    }
    FeedDivider(Modifier.padding(horizontal=14.dp))
}

@Composable internal fun CommunityStoriesHeader(count:Int,expanded:Boolean,onToggle:()->Unit,link:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    HorizontalDivider(thickness=2.dp,color=androidx.compose.ui.graphics.Color(0xFF8AD6BE))
    Row(Modifier.fillMaxWidth().background(colors.surfaceVariant).padding(horizontal=13.dp).testTag("home-communities-header"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).heightIn(min=44.dp).clickable(role=Role.Button,onClick=onToggle).semantics{contentDescription="${if(expanded)"Hide" else "Show"} stories from your communities, $count"}.testTag("home-communities-toggle"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Pixel(R.drawable.mz_community_following,null,Modifier.size(22.dp,20.dp))
            Text("From your communities",Modifier.weight(1f),fontFamily=FontFamily.Monospace,fontSize=14.sp,lineHeight=18.sp,fontWeight=FontWeight.Bold,color=colors.onSurface)
            Text(if(expanded)"[−]" else "[+ $count]",fontSize=13.sp,fontFamily=FontFamily.Monospace,color=colors.primary)
        }
        if(expanded)Text("See all →",Modifier.heightIn(min=44.dp).clickable(role=Role.Button){link("/following")}.padding(top=13.dp),fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=colors.primary)
    }
    FeedDivider()
}
@Composable internal fun CommunityStoryRow(story:CommunityStory,link:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=7.dp).testTag("home-community-story-${Routes.storyId(story.path)}"),verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(story.community,Modifier.clickable(role=Role.Button){link(story.communityPath)}.background(colors.surfaceVariant).padding(horizontal=6.dp,vertical=3.dp),fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=16.sp,fontWeight=FontWeight.SemiBold,color=colors.primary)
            story.age?.let{Text(it,style=panelMeta,color=colors.onSurfaceVariant)}
        }
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(story.title,Modifier.weight(1f).clickable(role=Role.Button){link(story.path)},fontSize=15.sp,lineHeight=21.sp,fontWeight=FontWeight.SemiBold,color=colors.onSurface)
            story.commentCount?.let{count->Row(Modifier.heightIn(min=44.dp).widthIn(min=44.dp).clickable(role=Role.Button){link("${story.path}#comments")}.semantics{contentDescription="$count comments"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Pixel(R.drawable.mz_feed_bubble,null,Modifier.size(16.dp),tint=colors.onSurfaceVariant);Text(count.toString(),fontFamily=FontFamily.Monospace,fontSize=13.sp,color=colors.onSurfaceVariant)
            }}
        }
    }
    FeedDivider()
}
