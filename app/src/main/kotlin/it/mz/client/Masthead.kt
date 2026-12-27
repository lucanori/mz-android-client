package it.mz.client

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.unit.sp
import it.mz.client.core.*
import java.time.ZonedDateTime
import java.time.ZoneId

private val Night=Color(0xFF1F1B48)
private val Sun=Color(0xFFFFDC76)
private val Ink=Color(0xFFE5E3FC)
private val Mint=Color(0xFF8CE4BB)
private val Line=Color(0xFF494570)
private val RowHeight=36.dp

internal data class HeaderArtwork(val sky:Int,val festive:Boolean)
/** Static MIT upstream pixel frames; no scheduled animation or background work. */
internal fun headerArtwork(time:ZonedDateTime):HeaderArtwork {
    val rome=time.withZoneSameInstant(ZoneId.of("Europe/Rome"))
    val winter=(rome.monthValue==12&&rome.dayOfMonth>=8)||(rome.monthValue==1&&rome.dayOfMonth<=6)
    val phase=when(rome.hour){in 6..8->0;in 9..14->1;in 15..18->2;else->3}
    val sky=if(winter) when(phase){0->R.drawable.mz_header_winter_dawn;1->R.drawable.mz_header_winter_day;2->R.drawable.mz_header_winter_dusk;else->R.drawable.mz_header_winter_night}
        else when(phase){0->R.drawable.mz_header_ordinary_dawn;1->R.drawable.mz_header_ordinary_day;2->R.drawable.mz_header_ordinary_dusk;else->R.drawable.mz_header_ordinary_night}
    return HeaderArtwork(sky,winter)
}

@Composable internal fun Masthead(state:ReaderState,login:()->Unit,navigate:(String)->Unit,back:()->Unit,logout:()->Unit,
    open:(String)->Unit,openChat:()->Unit,theme:ThemeMode,onTheme:(ThemeMode)->Unit,update:StableRelease?=null) {
    val context=LocalContext.current
    var accountMenu by remember { mutableStateOf(false) }
    var communityMenu by remember { mutableStateOf(false) }
    // A native Popup normally consumes Back itself. During the brief focus
    // handoff, the Activity may receive it instead; close only the open menu.
    BackHandler(enabled=communityMenu){communityMenu=false}
    var themeMenu by remember { mutableStateOf(false) }
    val notificationSettings=remember(context){NotificationSettings(context)}
    var notificationsEnabled by remember { mutableStateOf(notificationSettings.enabled) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)state.viewer?.let{notificationsEnabled=notificationSettings.setEnabled(true,it.name)}
    }
    LaunchedEffect(state.viewer?.name){accountMenu=false;communityMenu=false;notificationsEnabled=notificationSettings.enabled}
    val viewer=state.viewer
    val current=state.path.substringBefore('?').substringBefore('#')
    val community=current.takeIf(Routes::isCommunity)
    val enabled=!state.working
    val artwork=headerArtwork(ZonedDateTime.now(ZoneId.of("Europe/Rome")))
    Column(Modifier.fillMaxWidth().background(Night).testTag("mz-header")) {
        // The entire mast is a Home link, just like the mobile website.
        Box(Modifier.fillMaxWidth().height(66.dp).testTag("mz-mast")
            .clickable(enabled=enabled,role=Role.Button){navigate("/")}.semantics{contentDescription="Macchina Zero home"}) {
            Pixel(artwork.sky,null,Modifier.matchParentSize(),stretch=true)
            Row(Modifier.fillMaxSize().padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                Box(Modifier.size(35.dp,49.dp),contentAlignment=Alignment.Center) {
                    Pixel(R.drawable.mz_computer,null,Modifier.size(35.dp,31.dp))
                    if(artwork.festive)Pixel(R.drawable.mz_hat,null,Modifier.align(Alignment.TopCenter).size(32.dp,18.dp))
                }
                Column(Modifier.widthIn(max=218.dp).testTag("mz-wordmark")) {
                    Pixel(R.drawable.mz_logo,null,Modifier.size(151.dp,16.dp))
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("News & discussion from Italy",color=Color(0xFFE3DDFA),fontFamily=FontFamily.Monospace,fontSize=9.sp,lineHeight=11.sp,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis,modifier=Modifier.testTag("mz-subtitle"))
                        Spacer(Modifier.width(4.dp));Box(Modifier.size(5.dp,8.dp).background(Mint))
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().testTag("mz-tools")) {
            val narrow=maxWidth<350.dp
            val toolWidth=if(narrow)28.dp else 32.dp
            val showSubmitLabel=maxWidth>=600.dp
            Row(Modifier.fillMaxWidth().heightIn(min=RowHeight).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                HeaderAction("Play Miniere on website",enabled,{open(Routes.SITE+"/miniere")},Modifier.width(toolWidth).testTag("mz-miniere")) {
                    Pixel(R.drawable.mz_miniere,null,Modifier.size(22.dp,20.dp))
                }
                if(state.page?.chatAvailable==true) HeaderAction(if(state.chatActive)"Home chat, active" else "Home chat",enabled&&!state.loading&&!state.refreshing,openChat,Modifier.width(toolWidth).testTag("mz-chat")) {
                    Box {
                        Pixel(R.drawable.mz_chat,null,Modifier.size(22.dp,20.dp))
                        if(state.chatActive)Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(Night,CircleShape).padding(1.dp).background(Color(0xFF6CF4B4),CircleShape))
                    }
                }
                HeaderAction("Search stories",enabled,{navigate("/search")},Modifier.width(toolWidth).testTag("mz-search")) {
                    Pixel(R.drawable.mz_header_search,null,Modifier.size(18.dp),tint=Ink)
                }
                HeaderAction(if(community==null)"Submit to Home on website" else "Submit to ${community.removePrefix("/")} on website",enabled,
                    {open(Routes.SITE+(community?.plus("/submit")?:"/submit"))},Modifier.widthIn(min=44.dp).testTag("mz-submit")) {
                    if(showSubmitLabel)Row(Modifier.background(Sun).padding(horizontal=5.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        Pixel(R.drawable.mz_header_plus,null,Modifier.size(13.dp),tint=Night)
                        HeaderText("Submit",Night)
                    } else Box(Modifier.size(26.dp).background(Sun).testTag("mz-submit-icon"),contentAlignment=Alignment.Center) {
                        Pixel(R.drawable.mz_header_plus,null,Modifier.size(16.dp),tint=Night)
                    }
                }
                if(viewer!=null) HeaderAction(if(viewer.unreadReplies)"Unread replies" else "Replies",enabled,{navigate(Inbox.UNREAD_PATH)},Modifier.width(toolWidth).testTag("mz-inbox")) {
                    Pixel(R.drawable.mz_header_mail,null,Modifier.size(16.dp),tint=if(viewer.unreadReplies)Color(0xFFFF983D) else Ink)
                }
                if(update!=null) HeaderAction("Update available: ${update.tag}",enabled,{open(update.page)},Modifier.width(toolWidth).testTag("mz-update")) {
                    Pixel(R.drawable.mz_header_update,null,Modifier.size(18.dp).testTag("mz-update-glyph"),tint=Mint)
                }
                Box(Modifier.weight(1f),contentAlignment=Alignment.CenterEnd) {
                    HeaderAction(if(viewer==null)"Log in" else "Account, ${viewer.name}${viewer.balance?.let{", $it streetcred"}.orEmpty()}",enabled,
                        {if(viewer==null)login() else accountMenu=true},Modifier.fillMaxWidth().testTag("mz-account"),alignment=Alignment.CenterEnd) {
                        if(viewer==null)HeaderText("Log in",Ink)
                        else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.End) {
                            Avatar(Author(viewer.name,avatar=viewer.avatar),Modifier.size(24.dp).clip(CircleShape).testTag("mz-account-avatar"));Spacer(Modifier.width(4.dp))
                            Text(viewer.name,color=Ink,fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,softWrap=false,
                                overflow=TextOverflow.Ellipsis,modifier=Modifier.weight(1f,fill=false).testTag("mz-account-name"))
                            viewer.balance?.let { balance ->
                                Spacer(Modifier.width(4.dp));HeaderText(balance.toString(),Mint,Modifier.testTag("mz-balance"))
                                Spacer(Modifier.width(3.dp));Pixel(R.drawable.mz_coin,null,Modifier.size(12.dp).testTag("mz-account-coin"))
                            }
                        }
                    }
                    DropdownMenu(expanded=accountMenu&&viewer!=null,onDismissRequest={accountMenu=false}) {
                        if(viewer!=null) {
                            DropdownMenuItem(text={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){Pixel(R.drawable.mz_coin,null,Modifier.size(18.dp));Text("${viewer.balance ?: "—"} streetcred")}},onClick={accountMenu=false},enabled=false)
                            DropdownMenuItem(text={Text("My profile")},onClick={accountMenu=false;open("/u/${viewer.name}")})
                            DropdownMenuItem(text={Text("Bookmarked stories")},onClick={accountMenu=false;navigate("/saved")})
                            DropdownMenuItem(text={Text("Following")},onClick={accountMenu=false;navigate("/following")})
                            DropdownMenuItem(text={Text("Replies / inbox")},onClick={accountMenu=false;navigate(Inbox.UNREAD_PATH)})
                            DropdownMenuItem(text={Text(if(notificationsEnabled)"Reply notifications: on" else "Reply notifications: off")},
                                onClick={accountMenu=false
                                    if(notificationsEnabled){notificationSettings.cancel();notificationsEnabled=false}
                                    else if(android.os.Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                                        permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    else notificationsEnabled=notificationSettings.setEnabled(true,viewer.name)
                                })
                            DropdownMenuItem(text={Text("Account on website")},onClick={accountMenu=false;open(Routes.SITE+"/account")})
                            DropdownMenuItem(text={Text("Log out")},onClick={accountMenu=false;logout()})
                        }
                    }
                }
            }
            HorizontalDivider(Modifier.align(Alignment.BottomCenter),color=Line)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=RowHeight).testTag("mz-tabs")) {
            // Approximate the mobile website's responsive gap in physical-phone dp:
            // 14dp on narrow phones, growing to 23dp at the 412dp reference width.
            val tabGap=(14f+(maxWidth.value-360f)*9f/52f).coerceIn(14f,23f).dp
            // A native popup cannot exceed the actual window, even if a parent
            // is measured wider (e.g. split screen or a synthetic test viewport).
            val windowWidth=LocalConfiguration.current.screenWidthDp.dp
            val menuWidth=(minOf(maxWidth,windowWidth)-20.dp).coerceIn(0.dp,490.dp)
            val menuHeight=(LocalConfiguration.current.screenHeightDp.dp-190.dp).coerceIn(120.dp,520.dp)
            Row(Modifier.fillMaxWidth().heightIn(min=RowHeight).padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(tabGap)) {
                if(state.canBack) HeaderAction("Back",enabled,back){HeaderText("‹",Sun)}
                val tabs=if(community==null) listOf("Top" to "/","New" to "/new","Comments" to "/comments")
                    else listOf("Top" to community,"New" to "$community?show=new","Comments" to "$community?show=comments")
                for((label,path) in tabs) {
                    val selected=if(community==null) current==path else state.path.substringBefore('#')==path
                    HeaderTab(label,selected,enabled,{navigate(path)})
                }
                val communitySelected=current=="/communities"||current=="/following"
                Box {
                    HeaderTab("Communities",communitySelected,enabled,{if(viewer?.subscriptions?.isNotEmpty()==true)communityMenu=true else navigate("/communities")},chevron=viewer?.subscriptions?.isNotEmpty()==true)
                    if(communityMenu&&viewer?.subscriptions?.isNotEmpty()==true)Popup(popupPositionProvider=CenteredCommunityPopupPosition,
                        onDismissRequest={communityMenu=false},properties=PopupProperties(focusable=true,dismissOnBackPress=true,dismissOnClickOutside=true)) {
                        Surface(modifier=Modifier.width(menuWidth).heightIn(max=menuHeight).testTag("mz-community-menu"),shape=RectangleShape,
                            color=Color(0xFF27224E),border=BorderStroke(1.dp,Color(0xFF625994)),shadowElevation=4.dp) {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=2.dp)) {
                        CommunityDestination("Macchina Zero","Main feed",R.drawable.mz_computer,community==null&&current in setOf("/","/new","/comments")){communityMenu=false;navigate("/")}
                        CommunityDestination("Following","All subscriptions",R.drawable.mz_community_following,current=="/following"){communityMenu=false;navigate("/following")}
                        HorizontalDivider(color=Line)
                        viewer?.subscriptions?.forEach { subscription ->
                            CommunityDestination(subscription.name,null,R.drawable.mz_community_folder,community==subscription.path,subscription=true){communityMenu=false;navigate(subscription.path)}
                        }
                        HorizontalDivider(color=Line)
                        CommunityDestination("Browse all communities →",null,null,current=="/communities",browse=true){communityMenu=false;navigate("/communities")}
                        }
                        }
                    }
                }
            }
            Box {
                val dark=theme==ThemeMode.Dark||(theme==ThemeMode.System&&isSystemInDarkTheme())
                HeaderAction("Theme: ${theme.name}",true,{themeMenu=true},Modifier.width(36.dp).testTag("mz-theme")) {
                    Pixel(if(dark)R.drawable.mz_header_moon else R.drawable.mz_header_sun,null,Modifier.size(18.dp),tint=Ink)
                }
                DropdownMenu(expanded=themeMenu,onDismissRequest={themeMenu=false}) {
                    for(choice in ThemeMode.entries) DropdownMenuItem(text={Text(choice.name)},leadingIcon={
                        Pixel(when(choice){ThemeMode.System->R.drawable.mz_header_system;ThemeMode.Light->R.drawable.mz_header_sun;ThemeMode.Dark->R.drawable.mz_header_moon},null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurface)
                    },trailingIcon={if(theme==choice)Text("✓")},onClick={themeMenu=false;onTheme(choice)})
                }
            }
            }
        }
    }
}

@Composable private fun HeaderText(text:String,color:Color,modifier:Modifier=Modifier) {
    Text(text,color=color,fontFamily=FontFamily.Monospace,fontSize=12.sp,lineHeight=15.sp,fontWeight=FontWeight.SemiBold,maxLines=1,softWrap=false,overflow=TextOverflow.Ellipsis,modifier=modifier)
}
@Composable private fun HeaderAction(label:String,enabled:Boolean,onClick:()->Unit,modifier:Modifier=Modifier,alignment:Alignment=Alignment.Center,content:@Composable ()->Unit) {
    Box(modifier.heightIn(min=RowHeight).clickable(enabled=enabled,role=Role.Button,onClick=onClick)
        .semantics{contentDescription=label}.alpha(if(enabled)1f else .5f),contentAlignment=alignment){content()}
}
@Composable private fun HeaderTab(label:String,selected:Boolean,enabled:Boolean,onClick:()->Unit,chevron:Boolean=false) {
    Box(Modifier.heightIn(min=RowHeight).testTag("mz-tab-$label").selectable(selected=selected,enabled=enabled,role=Role.Tab,onClick=onClick)
        .drawBehind {
            if(selected) {
                val line=3.dp.toPx()
                drawRect(Sun,topLeft=Offset(0f,size.height-line),size=Size(size.width,line))
            }
        },contentAlignment=Alignment.Center) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            HeaderText(label,if(selected)Sun else Ink)
            if(chevron)Pixel(R.drawable.mz_header_chevron,null,Modifier.size(10.dp,6.dp),tint=Mint)
        }
    }
}

/** Center horizontally in the actual Android popup window, independent of
 * the Communities tab's anchor or scroll offset. Keep the menu below the tab
 * whenever it fits, otherwise clamp safely into the visible window. */
internal object CenteredCommunityPopupPosition:PopupPositionProvider {
    override fun calculatePosition(anchorBounds:IntRect,windowSize:IntSize,layoutDirection:LayoutDirection,popupContentSize:IntSize):IntOffset {
        val maxX=(windowSize.width-popupContentSize.width).coerceAtLeast(0)
        val maxY=(windowSize.height-popupContentSize.height).coerceAtLeast(0)
        return IntOffset(maxX/2,anchorBounds.bottom.coerceIn(0,maxY))
    }
}

/** Web's dark purple full-width destinations with real subscribed communities.
 * The popup remains native and scrolls inside the screen at long lists. */
@Composable private fun CommunityDestination(label:String,subtitle:String?,icon:Int?,selected:Boolean,subscription:Boolean=false,browse:Boolean=false,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().then(if(subscription)Modifier.background(if(selected)Color(0xFF332E67)else Night)else Modifier)
        .selectable(selected=selected,role=Role.Button,onClick=onClick).heightIn(min=44.dp).padding(horizontal=14.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        icon?.let{Pixel(it,null,Modifier.size(22.dp,20.dp))}
        Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(label,color=if(selected)Sun else if(browse)Mint else Color(0xFFF6F3FF),fontFamily=FontFamily.Monospace,fontSize=if(browse)13.sp else 14.sp,lineHeight=18.sp,
                fontWeight=if(subscription)FontWeight.Medium else FontWeight.SemiBold)
            subtitle?.let{Text(it,Modifier.weight(1f,fill=false),color=Color(0xFFC6C1EB),fontSize=12.sp,lineHeight=16.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}
        }
        if(selected)Text("✓",color=Sun,fontSize=14.sp,fontWeight=FontWeight.Bold)
    }
}
