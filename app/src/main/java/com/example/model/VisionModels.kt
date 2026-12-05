package com.example.model

enum class VisionMode(
    val id: String,
    val label: String,
    val shortLabel: String,
    val description: String,
    val defaultPrompt: String
) {
    IDENTIFY(
        id = "identify",
        label = "Identify",
        shortLabel = "Identify",
        description = "Objects, species, products & landmarks",
        defaultPrompt = "Identify the primary subjects in this image. Give a clear title, category, concise summary, key factual observations, any visible text, dominant hex colors, and 3 helpful follow-up questions."
    ),
    OCR(
        id = "ocr",
        label = "Extract Text",
        shortLabel = "OCR",
        description = "Transcribe, organize & copy visible text",
        defaultPrompt = "Perform high-accuracy OCR on this image. Extract all readable text faithfully in extractedText (preserving structure and line breaks), summarize what the document/sign is about, list key entities or numbers in keyFindings, and suggest follow-up actions."
    ),
    INSPECT(
        id = "inspect",
        label = "Inspect & Solve",
        shortLabel = "Solve",
        description = "Diagrams, equations, code & troubleshooting",
        defaultPrompt = "Inspect this technical image, diagram, equation, UI, or object closely. Diagnose or solve what is shown step-by-step in keyFindings, summarize the conclusion, extract any labels/code in extractedText, and suggest 3 next-step questions."
    ),
    SCENE(
        id = "scene",
        label = "Scene & Color",
        shortLabel = "Scene",
        description = "Composition, lighting & hex palette",
        defaultPrompt = "Analyze the visual composition, lighting, environment, materials, and mood of this scene. Provide 4 to 6 accurate dominant hex color codes (e.g. #1A2B3C) in colorHexes, key visual observations in keyFindings, and suggest creative or technical follow-ups."
    ),
    CUSTOM(
        id = "custom",
        label = "Ask Vision",
        shortLabel = "Ask",
        description = "Ask anything specific about this image",
        defaultPrompt = "Analyze this image and answer the user's question thoroughly with structured findings."
    );

    companion object {
        fun fromId(id: String): VisionMode =
            entries.firstOrNull { it.id == id } ?: IDENTIFY
    }
}

data class VisionAnalysisResult(
    val title: String,
    val category: String,
    val confidenceNote: String,
    val summary: String,
    val keyFindings: List<String>,
    val extractedText: String,
    val colorHexes: List<String>,
    val suggestedFollowUps: List<String>
)

data class VisionPreset(
    val id: String,
    val title: String,
    val subtitle: String,
    val mode: VisionMode,
    val prompt: String
)

data class ChatTurn(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false
)

object VisionPresets {
    val all: List<VisionPreset> = listOf(
        VisionPreset(
            id = "nutrition",
            title = "Label & Nutrition Decoder",
            subtitle = "Break down ingredients, macros, and allergens",
            mode = VisionMode.OCR,
            prompt = "Read this product label or nutrition panel. Transcribe key text, highlight nutritional highlights, allergens, or additives in keyFindings, and give an objective summary."
        ),
        VisionPreset(
            id = "botanical",
            title = "Botanical & Plant Care",
            subtitle = "Identify species, leaf health, and care tips",
            mode = VisionMode.IDENTIFY,
            prompt = "Identify this plant or botanical specimen. Assess visible leaf/soil health and provide practical light, watering, and care recommendations in keyFindings."
        ),
        VisionPreset(
            id = "receipt",
            title = "Receipt & Expense Parser",
            subtitle = "Extract merchant, date, line items, and totals",
            mode = VisionMode.OCR,
            prompt = "Extract the merchant name, date, currency, line items, tax, and total from this receipt or invoice. Put the clean itemized transcript in extractedText and totals breakdown in keyFindings."
        ),
        VisionPreset(
            id = "debug",
            title = "Code & Hardware Debugger",
            subtitle = "Inspect screens, circuits, or error messages",
            mode = VisionMode.INSPECT,
            prompt = "Examine this code snippet, error dialog, or hardware setup. Explain the likely root cause and provide clear, actionable troubleshooting steps in keyFindings."
        ),
        VisionPreset(
            id = "design",
            title = "Design & Palette Critique",
            subtitle = "Extract hex colors, hierarchy, and lighting",
            mode = VisionMode.SCENE,
            prompt = "Evaluate the visual design, typography, contrast, and color harmony of this image. Provide accurate hex palette swatches in colorHexes and constructive observations in keyFindings."
        )
    )
}
