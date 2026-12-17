package ly.anoma.hex

// Simulate a fresh field with no personalization or shield mode.
object Profiles {
    const val shielded = false
    val active: String get() = throw AssertionError("No user profile")
}
