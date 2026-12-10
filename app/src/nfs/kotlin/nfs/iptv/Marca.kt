package nfs.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Cores do NFS IPTV. */
object Marca {
    const val nome = "NFS IPTV"
    val fundo = Color(0xFF0B0F17)
    val superficie = Color(0xFF151B27)
    val superficie2 = Color(0xFF1F2737)
    val destaque = Color(0xFF00B4FF)
    val sobreDestaque = Color.Black
    val foco = Color(0xFF00B4FF)
    val textoSuave = Color(0xFF9AA4B2)
    val ouro = Color(0xFFFFC107)
}

@Composable
fun Logo(tamanho: TextUnit = 22.sp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.background(Marca.destaque, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 2.dp)
        ) {
            Text("NFS", color = Color.Black, fontWeight = FontWeight.Black, fontSize = tamanho)
        }
        Spacer(Modifier.width(6.dp))
        Text("IPTV", color = Color.White, fontWeight = FontWeight.Bold, fontSize = tamanho)
    }
}
