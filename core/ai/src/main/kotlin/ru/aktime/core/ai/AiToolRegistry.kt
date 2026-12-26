package ru.aktime.core.ai

import java.util.UUID
import ru.aktime.core.ai.tools.coreTools
import ru.aktime.core.ai.tools.projectsCareerTools
import ru.aktime.core.ai.tools.scheduleWeekTools
import ru.aktime.core.ai.tools.settingsNavTools
import ru.aktime.core.ai.tools.studentLifeTools
import ru.aktime.core.ai.tools.studyTools
import ru.aktime.core.ai.tools.systemTools

class AiToolRegistry(tools: List<AiTool>) {
    private val byName: Map<String, AiTool> = tools.associateBy { it.spec.name }

    init {
        require(byName.size == tools.size) { "Duplicate AI tool name detected" }
    }

    val all: List<AiTool> = tools

    fun find(name: String): AiTool? = byName[name]

    fun specsFor(domains: Set<ToolDomain>): List<ToolSpec> =
        all.filter { it.spec.domain in domains }.map { it.spec }

    fun domainSummary(): List<Pair<ToolDomain, List<ToolSpec>>> =
        ToolDomain.entries.filter { it != ToolDomain.CORE }.map { domain ->
            domain to all.filter { it.spec.domain == domain }.map { it.spec }
        }

    companion object {
        fun default(): AiToolRegistry = AiToolRegistry(
            coreTools() +
                settingsNavTools() +
                scheduleWeekTools() +
                studyTools() +
                projectsCareerTools() +
                studentLifeTools() +
                systemTools()
        )
    }
}

fun plannedAction(
    callId: String,
    toolName: String,
    title: String,
    summary: String,
    op: PendingOperation,
    before: String = "",
    after: String = "",
    risk: ActionRisk = ActionRisk.NORMAL,
    reversible: Boolean = true,
    riskNote: String = ""
): PlannedAction = PlannedAction(
    id = UUID.randomUUID().toString(),
    callId = callId,
    toolName = toolName,
    title = title,
    summary = summary,
    before = before,
    after = after,
    risk = risk,
    reversible = reversible,
    riskNote = riskNote,
    payloadJson = encodeOp(op)
)

fun readTool(
    name: String,
    domain: ToolDomain,
    description: String,
    schema: String = """{"type":"object","properties":{}}""",
    handler: suspend (args: kotlinx.serialization.json.JsonObject, ctx: ToolContext) -> ToolResult
): AiTool = object : AiTool {
    override val spec = ToolSpec(name, domain, ToolKind.READ, description, schema)
    override suspend fun read(args: kotlinx.serialization.json.JsonObject, ctx: ToolContext) = handler(args, ctx)
}

fun writeTool(
    name: String,
    domain: ToolDomain,
    description: String,
    schema: String,
    planner: suspend (callId: String, args: kotlinx.serialization.json.JsonObject, ctx: ToolContext) -> PlanResult
): AiTool = object : AiTool {
    override val spec = ToolSpec(name, domain, ToolKind.WRITE, description, schema)
    override suspend fun plan(callId: String, args: kotlinx.serialization.json.JsonObject, ctx: ToolContext) =
        planner(callId, args, ctx)
}
