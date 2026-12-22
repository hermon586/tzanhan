package io.github.colonelpanic8.freefall.data

import android.content.SharedPreferences

/** JVM preferences with staged edits, so missing apply/commit calls are observable. */
internal class InMemoryPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll() = values.toMap()

    override fun contains(key: String) = key in values

    override fun getString(
        key: String,
        defValue: String?,
    ) = (values[key] as String?) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(
        key: String,
        defValues: Set<String>?,
    ) = (values[key] as Set<String>?) ?: defValues

    override fun getBoolean(
        key: String,
        defValue: Boolean,
    ) = values.getOrDefault(key, defValue) as Boolean

    override fun getInt(
        key: String,
        defValue: Int,
    ) = values.getOrDefault(key, defValue) as Int

    override fun getLong(
        key: String,
        defValue: Long,
    ) = values.getOrDefault(key, defValue) as Long

    override fun getFloat(
        key: String,
        defValue: Float,
    ) = values.getOrDefault(key, defValue) as Float

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners.remove(listener)
    }

    override fun edit(): SharedPreferences.Editor = Editor()

    private inner class Editor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var clearing = false

        override fun putString(
            key: String,
            value: String?,
        ) = apply { pending[key] = value }

        override fun putStringSet(
            key: String,
            values: Set<String>?,
        ) = apply { pending[key] = values?.toSet() }

        override fun putBoolean(
            key: String,
            value: Boolean,
        ) = apply { pending[key] = value }

        override fun putInt(
            key: String,
            value: Int,
        ) = apply { pending[key] = value }

        override fun putLong(
            key: String,
            value: Long,
        ) = apply { pending[key] = value }

        override fun putFloat(
            key: String,
            value: Float,
        ) = apply { pending[key] = value }

        override fun remove(key: String) = apply { pending[key] = null }

        override fun clear() = apply { clearing = true }

        override fun apply() {
            val before = values.toMap()
            if (clearing) values.clear()
            pending.forEach { (key, value) ->
                if (value == null) values.remove(key) else values[key] = value
            }
            pending.clear()
            clearing = false
            (before.keys + values.keys).filter { before[it] != values[it] }.forEach { key ->
                listeners.toList().forEach { it.onSharedPreferenceChanged(this@InMemoryPreferences, key) }
            }
        }

        override fun commit(): Boolean {
            apply()
            return true
        }
    }
}
