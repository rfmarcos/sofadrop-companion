package com.rfmarcos.sofadrop.companion

object AccessibilityServicesCodec {

    private fun parse(raw: String?): List<String> =
        raw.orEmpty().split(':').map { it.trim() }.filter { it.isNotEmpty() }

    fun contains(raw: String?, service: String): Boolean =
        parse(raw).any { it == service }

    fun add(raw: String?, service: String): String {
        val current = parse(raw)
        if (service in current) return current.joinToString(":")
        return (current + service).joinToString(":")
    }

    fun remove(raw: String?, service: String): String =
        parse(raw).filter { it != service }.joinToString(":")
}
