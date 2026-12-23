package ru.aktime.core.navigation

data class PortfolioSource(val module:String,val id:String) {
    val reference get() = "portfolio/$module/$id"
    val key get() = ModuleKey("career",reference)

    companion object {
        fun parse(reference:String):PortfolioSource? {
            if(!reference.startsWith("portfolio/")) return null
            val parts=reference.removePrefix("portfolio/").split('/',limit=2)
            if(parts.size!=2 || parts[0] !in setOf("practice","diary","thesis","materials") || parts[1].isBlank()) return null
            return PortfolioSource(parts[0],parts[1])
        }
    }
}
