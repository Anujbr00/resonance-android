package app.resonance

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF090D0B)
private val Surface = Color(0xFF151C18)
private val Green = Color(0xFF20C879)
private val Muted = Color(0xFF9BAAA1)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                background = Bg, surface = Surface, primary = Green,
                onBackground = Color.White, onSurface = Color.White
            )) {
                ResonanceApp(
                    onEnableDetection = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    onOpenWebsite = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://resonance.env.pm"))) }
                )
            }
        }
    }
}

@Composable
private fun ResonanceApp(onEnableDetection: () -> Unit, onOpenWebsite: () -> Unit) {
    var selected by remember { mutableIntStateOf(0) }
    val tabs = listOf("Home", "Stats", "History", "Profile")
    val icons = listOf(Icons.Default.Home, Icons.Default.BarChart, Icons.Default.History, Icons.Default.Person)
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF101612)) {
                tabs.forEachIndexed { index, label ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Icon(icons[index], contentDescription = label) },
                        label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Green, selectedTextColor = Green,
                            indicatorColor = Color(0xFF183A29),
                            unselectedIconColor = Muted, unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { padding ->
        when (selected) {
            0 -> HomePage(Modifier.padding(padding), onEnableDetection)
            1 -> StatsPage(Modifier.padding(padding))
            2 -> HistoryPage(Modifier.padding(padding))
            else -> ProfilePage(Modifier.padding(padding), onEnableDetection, onOpenWebsite)
        }
    }
}

@Composable
private fun PageHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun HomePage(modifier: Modifier, onEnableDetection: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item { PageHeader("Your listening", "Your music, remembered.") }
        item {
            Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(20.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(Green, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text("SCROBBLING SETUP", color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Text("Connect your listening", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                Text("Allow Resonance to detect music playing in other apps. Eligible listens will be sent to your account.",
                    color = Muted, fontSize = 13.sp)
                Button(onClick = onEnableDetection, colors = ButtonDefaults.buttonColors(containerColor = Green, contentColor = Color.Black)) {
                    Icon(Icons.Default.GraphicEq, null); Spacer(Modifier.width(8.dp)); Text("Enable music detection")
                }
            }
        }
        item { SectionTitle("NOW PLAYING") }
        item {
            Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(54.dp).background(Color(0xFF24372C), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.MusicNote, null, tint = Green, modifier = Modifier.size(28.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Nothing playing yet", fontWeight = FontWeight.SemiBold)
                    Text("Detected tracks will appear here", color = Muted, fontSize = 12.sp)
                }
                Icon(Icons.Default.GraphicEq, null, tint = Green)
            }
        }
        item { SectionTitle("RECENT SCROBBLES") }
        item { EmptyState("Your recent scrobbles will appear here after your account is connected.") }
        item { SectionTitle("TODAY") }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricCard("0", "Scrobbles", Modifier.weight(1f))
                MetricCard("0", "Artists", Modifier.weight(1f))
                MetricCard("0 min", "Listening", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatsPage(modifier: Modifier) {
    var period by remember { mutableStateOf("MONTH") }
    var category by remember { mutableStateOf("ALL") }
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("Your Stats", "Explore your listening patterns.") }
        item { FilterRow(listOf("MONTH", "6 MONTHS", "YEAR", "LIFETIME"), period) { period = it } }
        item { FilterRow(listOf("ALL", "ARTISTS", "TRACKS", "ALBUMS"), category) { category = it } }
        item { SectionTitle("TOP TRACKS") }
        item { EmptyState("Your top tracks will appear here.") }
        item { SectionTitle("TOP ARTISTS") }
        item { EmptyState("Your most-played artists will appear here.") }
        item { SectionTitle("TOP ALBUMS") }
        item { EmptyState("Your top albums will appear here.") }
        item { SectionTitle("LISTENING ACTIVITY") }
        item { EmptyState("Your listening charts will appear here.") }
    }
}

@Composable
private fun HistoryPage(modifier: Modifier) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("History", "Every listen, in order.") }
        item {
            OutlinedTextField(value = "", onValueChange = {}, enabled = false,
                modifier = Modifier.fillMaxWidth(), placeholder = { Text("Search tracks and artists") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(14.dp))
        }
        item { EmptyState("Your listening history will appear here after your first scrobble.") }
    }
}

@Composable
private fun ProfilePage(modifier: Modifier, onEnableDetection: () -> Unit, onOpenWebsite: () -> Unit) {
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 18.dp),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { PageHeader("Profile", "Your Resonance account.") }
        item {
            Column(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(68.dp).background(Color(0xFF1B3B2A), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Person, null, tint = Green, modifier = Modifier.size(34.dp))
                }
                Text("Not connected", fontWeight = FontWeight.SemiBold)
                Text("Account login is coming next", color = Muted, fontSize = 13.sp)
            }
        }
        item { SettingRow("Account", "Connect your Resonance account", Icons.Default.AccountCircle) { } }
        item { SettingRow("Music detection", "Grant notification access", Icons.Default.GraphicEq, onEnableDetection) }
        item { SettingRow("Import listening history", "Open Resonance website importer", Icons.Default.OpenInBrowser, onOpenWebsite) }
        item { SettingRow("About", "Resonance for Android · 0.1.0", Icons.Default.Info) { } }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Green, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
}
@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(16.dp)).padding(20.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
@Composable
private fun MetricCard(value: String, label: String, modifier: Modifier) {
    Column(modifier.background(Surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
        Text(value, color = Green, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 11.sp)
    }
}
@Composable
private fun FilterRow(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(24.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { option ->
            val active = option == selected
            Text(option, modifier = Modifier.weight(1f).background(if (active) Color(0xFF164B32) else Color.Transparent, RoundedCornerShape(20.dp))
                .clickable { onSelect(option) }.padding(vertical = 10.dp),
                color = if (active) Green else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        }
    }
}
@Composable
private fun SettingRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Surface, RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(15.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Green); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }
        Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}
