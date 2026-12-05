package com.paraoops.ai

/** Look of the AI-generated scenes. The prompt prefix is added to every scene so the style stays consistent. */
enum class VideoStyle(val label: String, val prompt: String) {
    PHOTO(
        "Cinematic",
        "Cinematic photorealistic film still, dramatic lighting, shallow depth of field."
    ),
    MYTHICAL_2D(
        "2D mythical",
        "2D hand-drawn illustration of a mythical legend, ornate storybook art, rich saturated colors, " +
            "painted textures, epic mythological atmosphere."
    ),
    TODDLER_3D(
        "3D toddlers",
        "Stylized 3D animated children's cartoon with cute toddler characters, soft rounded shapes, " +
            "big friendly eyes, bright cheerful colors, gentle lighting, wholesome and family-friendly, " +
            "characters fully clothed."
    ),
}
