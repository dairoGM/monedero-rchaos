package com.rchaos.monedero.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.rchaos.monedero.R

enum class CardSound { Assigned, Free, Foreign }

fun interface CardSounds { fun play(sound: CardSound) }

/** Usa el volumen multimedia: suena aunque el telefono tenga el timbre en silencio. */
class PoolCardSounds(context: Context) : CardSounds {
    private val pool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    ).build()
    private val ids = mapOf(
        CardSound.Assigned to pool.load(context, R.raw.tarjeta_asignada, 1),
        CardSound.Free to pool.load(context, R.raw.tarjeta_libre, 1),
        CardSound.Foreign to pool.load(context, R.raw.codigo_ajeno, 1)
    )
    override fun play(sound: CardSound) { pool.play(ids.getValue(sound), 1f, 1f, 1, 0, 1f) }
}
