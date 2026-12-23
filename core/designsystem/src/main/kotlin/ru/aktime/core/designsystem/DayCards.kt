package ru.aktime.core.designsystem

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
fun DayHero(icon:Int,context:String,title:String,detail:String="",content:@Composable ColumnScope.()->Unit={}) {
    val colors=MaterialTheme.colorScheme
    val surface=colors.primary.copy(alpha=0.12f).compositeOver(colors.surface)
    Panel(Modifier.fillMaxWidth(),color=surface) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Glyph(icon,tint=colors.primary)
                Text(context,style=MaterialTheme.typography.labelLarge,color=colors.primary)
            }
            Text(title,Modifier.semantics { heading() },style=MaterialTheme.typography.headlineSmall)
            if(detail.isNotBlank()) Text(detail,style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
            content()
        }
    }
}

@Composable
fun DayBadge(label:String,background:Color=MaterialTheme.colorScheme.secondaryContainer,
             foreground:Color=MaterialTheme.colorScheme.onSecondaryContainer) {
    Surface(shape=MaterialTheme.shapes.small,color=background,contentColor=foreground) {
        Text(label,Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelMedium)
    }
}
