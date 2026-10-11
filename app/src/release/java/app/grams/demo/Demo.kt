package app.grams.demo

import app.grams.AppContainer

/** Release builds carry no demo data. */
object Demo {
    const val ENABLED = false

    @Suppress("UNUSED_PARAMETER")
    suspend fun seed(c: AppContainer, theme: String?) = Unit
}
