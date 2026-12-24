package com.niutrip.app.ui.common


fun absoluteMediaUrl(path: String): String =
    if (path.startsWith("http")) path else com.niutrip.app.Environment.api.substringBefore("/api/") + path
