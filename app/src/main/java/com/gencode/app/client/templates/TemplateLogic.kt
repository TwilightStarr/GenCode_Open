package com.gencode.app.client.templates

import kotlinx.serialization.Serializable

/**
 * Hazır görev şablonu. [body] içindeki [SLOT] yerine yazı kutusundaki metin konur; kutu boşsa yer tutucu silinir ve
 * kullanıcı ayrıntıyı sonuna yazar. Böylece "giriş ekranı çöküyor" yazıp "Hatayı düzelt"e dokunmak tam bir talimat
 * üretir.
 */
@Serializable
data class TaskTemplate(
    val id: String,
    val title: String,
    val body: String,
    val builtIn: Boolean = false,
)

object TemplateLogic {
    const val SLOT = "{girdi}"
    const val MAX_TITLE = 40
    const val MAX_BODY = 4_000

    val BUILT_IN: List<TaskTemplate> = listOf(
        TaskTemplate(
            "fix", "Hatayı düzelt",
            "Şu hatayı düzelt: $SLOT\n\nÖnce hatanın nedenini bul ve bana kısaca söyle. Sonra en küçük, güvenli düzeltmeyi yap. " +
                "Hatayı yakalayan bir test ekle ya da mevcut testi güncelle, testleri çalıştır. Sonunda neyi neden değiştirdiğini özetle.",
            builtIn = true,
        ),
        TaskTemplate(
            "test", "Test yaz",
            "Şunun için test yaz: $SLOT\n\nProjenin mevcut test düzenine ve araçlarına uy. Normal durumları, sınır durumlarını " +
                "ve hata durumlarını kapsa. Testleri çalıştır, hepsinin geçtiğini göster. Uygulama kodunu değiştirmen gerekirse önce sor.",
            builtIn = true,
        ),
        TaskTemplate(
            "review", "PR'ı incele",
            "Şu değişikliği incele: $SLOT\n\nHataları, eksik testleri, güvenlik ve performans sorunlarını bul. Her bulguyu dosya ve satırla, " +
                "önem sırasına göre yaz. Kodu değiştirme, yalnızca rapor ver.",
            builtIn = true,
        ),
        TaskTemplate(
            "explain", "Kodu açıkla",
            "Şunu açıkla: $SLOT\n\nNe yaptığını, nasıl çalıştığını ve önemli dosyaları kısa ve sade anlat. Kodu değiştirme.",
            builtIn = true,
        ),
        TaskTemplate(
            "refactor", "Yeniden düzenle",
            "Şunu davranışını değiştirmeden yeniden düzenle: $SLOT\n\nOkunabilirliği artır, tekrarı azalt. Önce mevcut testleri çalıştır, " +
                "düzenlemeden sonra yine çalıştır ve geçtiklerini göster.",
            builtIn = true,
        ),
        TaskTemplate(
            "feature", "Özellik ekle",
            "Şu özelliği ekle: $SLOT\n\nÖnce kısa bir plan yaz. Projenin mevcut yapısına uy, test ekle, testleri çalıştır ve sonunda " +
                "değişen dosyaları özetle.",
            builtIn = true,
        ),
        TaskTemplate(
            "docs", "Belgele",
            "Şunu belgele: $SLOT\n\nREADME ya da kod yorumlarını güncelle; kullanım örneği ekle. Kod davranışını değiştirme.",
            builtIn = true,
        ),
    )

    /** Şablonu yazı kutusundaki metinle birleştirir. */
    fun apply(template: TaskTemplate, draft: String): String {
        val input = draft.trim()
        val body = template.body
        return if (SLOT in body) {
            if (input.isEmpty()) {
                // Yer tutucunun satırı sona alınır: imleç oradadır, kullanıcı ayrıntıyı doğrudan yazar.
                val lines = body.lines()
                val slotLine = lines.first { SLOT in it }
                val rest = lines.filterNot { it === slotLine }.joinToString("\n").trim()
                listOf(rest, slotLine.replace(SLOT, "").trimEnd() + " ").filter { it.isNotBlank() }.joinToString("\n\n")
            } else {
                body.replace(SLOT, input)
            }
        } else {
            if (input.isEmpty()) body else body.trimEnd() + "\n\n" + input
        }
    }

    /** Kullanıcı şablonunu doğrular; hatalıysa null. */
    fun validate(title: String, body: String): Pair<String, String>? {
        val t = title.trim()
        val b = body.trim()
        if (t.isEmpty() || t.length > MAX_TITLE || b.isEmpty() || b.length > MAX_BODY) return null
        return t to b
    }

    /** Yerleşik şablonlar önce, sonra kullanıcınınkiler (eklenme sırasıyla). */
    fun all(custom: List<TaskTemplate>): List<TaskTemplate> = BUILT_IN + custom
}
