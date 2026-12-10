package nfs.iptv

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nfsiptv.app.R

/** Cores do WF IPTV, tiradas do logotipo: azul-marinho no fundo, azul do "W" e laranja do "F". */
object Marca {
    const val nome = "WF IPTV"
    val fundo = Color(0xFF0A1129)
    val superficie = Color(0xFF121C3D)
    val superficie2 = Color(0xFF1B2A57)
    val destaque = Color(0xFFFF9431)      // laranja do "F" e do "IPTV"
    val sobreDestaque = Color(0xFF0A1129)
    val foco = Color(0xFF3D7BFF)          // azul do "W" (borda do item selecionado no controle)
    val textoSuave = Color(0xFFA7B4D8)
    val ouro = Color(0xFFFFB13D)
}

@Composable
fun Logo(tamanho: TextUnit = 22.sp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painterResource(R.drawable.logo_wf), "WF IPTV",
            modifier = Modifier.size((tamanho.value * 2.1f).dp).clip(RoundedCornerShape(8.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Color(0xFF3D7BFF), fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black)) { append("W") }
                withStyle(SpanStyle(color = Marca.destaque, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Black)) { append("F") }
                withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)) { append(" IPTV") }
            },
            fontSize = tamanho,
        )
    }
}
