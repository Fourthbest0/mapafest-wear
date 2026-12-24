package mx.mapafest.wear

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.io.IOException

// Lanza IOException si Firebase no está configurado (falta
// google-services.json) o si falla la escritura.
suspend fun reportarEvento(
    context: Context,
    evento: EventoMovil,
    motivo: String,
    comentario: String,
) {
    if (FirebaseApp.getApps(context).isEmpty()) {
        throw IOException("Firebase no está configurado en esta build")
    }
    val datos = hashMapOf(
        "evento_id" to evento.id,
        "evento_nombre" to evento.nombre,
        "motivo" to motivo.trim().take(100),
        "comentario" to comentario.trim().take(500),
        "creado_en" to FieldValue.serverTimestamp(),
    )
    FirebaseFirestore.getInstance()
        .collection("reportes")
        .add(datos)
        .await()
}
