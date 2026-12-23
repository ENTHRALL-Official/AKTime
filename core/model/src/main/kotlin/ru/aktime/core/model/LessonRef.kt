package ru.aktime.core.model

import java.time.LocalDate

data class LessonRef(val date:LocalDate,val number:Int,val subject:String) {
    val reference get() = "lesson/$date/$number/$subject"

    fun matchesMaterial(note:Note):Boolean =
        note["subject"].trim().equals(subject.trim(),ignoreCase=true) && note["date"]==date.toString() &&
            note["slot"].ifBlank { note["number"] }.toIntOrNull()==number

    companion object {
        fun parse(reference:String):LessonRef? {
            if(!reference.startsWith("lesson/")) return null
            val parts=reference.removePrefix("lesson/").split('/',limit=3)
            if(parts.size!=3 || parts[2].isBlank()) return null
            val date=runCatching { LocalDate.parse(parts[0]) }.getOrNull() ?: return null
            val number=parts[1].toIntOrNull()?.takeIf { it>=0 } ?: return null
            return LessonRef(date,number,parts[2])
        }
    }
}

fun Note.materialRoot()=this["root"].ifBlank { id }

fun List<Note>.latestMaterials():List<Note> = filter { it.module=="materials" }
    .groupBy { it.materialRoot() }.values.mapNotNull { versions -> versions.maxByOrNull { it.updated } }
