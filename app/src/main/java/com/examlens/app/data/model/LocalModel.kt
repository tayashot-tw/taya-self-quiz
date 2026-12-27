package com.examlens.app.data.model

enum class LocalModel(
    val bytes: Long,
    val revision: String,
    val sha256: String,
    val sizeLabel: String
) {
    E2B(
        2_481_831_936L, "c6a1202a829ddd234650c1adaebfa7215c935c8b",
        "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415", "2.48 GB"
    ),
    E4B(
        3_486_040_064L, "b36a48015f01c40eb6f973fc4dd3b7e67d1f734e",
        "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d", "3.49 GB"
    );

    val fileName get() = "gemma-4-$name-it.litertlm"
    val url get() = "https://huggingface.co/litert-community/gemma-4-$name-it-litert-lm/resolve/$revision/$fileName"
}

enum class RecognitionMode(val model: LocalModel? = null) {
    OFFLINE, E2B(LocalModel.E2B), E4B(LocalModel.E4B), CLOUD;

    companion object {
        fun restore(saved: String?, provider: AiProvider): RecognitionMode {
            // Only a missing preference signifies an upgrade from the pre-local-model app.
            if (saved == null && provider != AiProvider.OFFLINE) return CLOUD
            return entries.firstOrNull { it.name == saved } ?: OFFLINE
        }
    }
}
