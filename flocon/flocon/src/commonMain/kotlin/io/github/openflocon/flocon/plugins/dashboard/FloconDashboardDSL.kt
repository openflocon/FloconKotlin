package io.github.openflocon.flocon.plugins.dashboard

import io.github.openflocon.flocon.plugins.dashboard.builder.FormBuilder
import io.github.openflocon.flocon.plugins.dashboard.builder.SectionBuilder
import io.github.openflocon.flocon.plugins.dashboard.model.DashboardConfig
import io.github.openflocon.flocon.plugins.dashboard.model.DashboardScope
import io.github.openflocon.flocon.plugins.dashboard.model.config.ContainerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch

/**
 * Creates a reactive dashboard, updated while [scope] is active.
 * Static containers and [StateFlow] values are included in the first update.
 * Other sections and forms appear in declaration order as their flows emit.
 *
 * @param id The unique identifier for the dashboard.
 * @param scope The scope collecting the sections flows.
 * @param block The builder block to define sections.
 * @return A [Job] representing the dashboard lifecycle.
 */
fun FloconDashboardPlugin.dashboard(
    id: String,
    scope: CoroutineScope,
    block: DashboardScope.() -> Unit,
): Job {
    // distinct job to allow manual cancellation without affecting the parent scope,
    // and SupervisorJob to prevent child failures from cancelling the parent.
    val job = SupervisorJob(scope.coroutineContext[Job])
    val dashboardCoroutineScope = CoroutineScope(scope.coroutineContext + job)

    val dashboardScope = DashboardScopeImpl()
    dashboardScope.block()

    dashboardCoroutineScope.launch {
        val flows = dashboardScope.flows
        val sectionsFlow = if (flows.isEmpty()) {
            flowOf(emptyList())
        } else {
            combine(flows) { it.filterNotNull() }
        }

        sectionsFlow.collect { containers ->
            val config = DashboardConfig(id = id, containers = containers)
            registerDashboard(config)
        }
    }

    return job
}

internal class DashboardScopeImpl : DashboardScope {
    internal val flows = mutableListOf<Flow<ContainerConfig?>>()

    private fun <T> addReactiveContainer(flow: Flow<T>, build: (T) -> ContainerConfig) {
        val containers: Flow<ContainerConfig?> = flow.map { build(it) }
        // combine waits for every flow. StateFlow already provides an initial value.
        flows.add(if (flow is StateFlow<*>) containers else containers.onStart { emit(null) })
    }

    /**
     * Adds a reactive section to the dashboard.
     * The section will be re-rendered whenever the [flow] emits a new value.
     *
     * @param name The name of the section.
     * @param flow The [Flow] providing the data for the section.
     * @param content The builder to construct the section content based on the data.
     */
    override fun <T> section(name: String, flow: Flow<T>, content: SectionBuilder.(T) -> Unit) {
        addReactiveContainer(flow) { item ->
            SectionBuilder(name)
                .apply { content(item) }
                .build()
        }
    }

    /**
     * Adds a static section to the dashboard.
     * The section is rendered immediately and does not update automatically.
     *
     * @param name The name of the section.
     * @param content The builder to construct the section content.
     */
    override fun section(name: String, content: SectionBuilder.() -> Unit) {
        val config = SectionBuilder(name)
            .apply { content() }
            .build()
        flows.add(flowOf(config))
    }

    /**
     * Adds a reactive form to the dashboard.
     * The form will be re-rendered whenever the [flow] emits a new value.
     *
     * @param name The name of the form.
     * @param submitText The text to display on the submit button.
     * @param onSubmitted The callback to be invoked when the form is submitted.
     * @param flow The [Flow] providing the data for the form.
     * @param content The builder to construct the form content based on the data.
     */
    override fun <T> form(
        name: String,
        submitText: String,
        onSubmitted: (Map<String, String>) -> Unit,
        flow: Flow<T>,
        content: FormBuilder.(T) -> Unit
    ) {
        addReactiveContainer(flow) { item ->
            FormBuilder(
                name = name,
                submitText = submitText,
                onSubmitted = onSubmitted
            ).apply {
                content(item)
            }.build()
        }
    }

    /**
     * Adds a static form to the dashboard.
     * The form is rendered immediately and does not update automatically.
     *
     * @param name The name of the form.
     * @param submitText The text to display on the submit button.
     * @param onSubmitted The callback to be invoked when the form is submitted.
     * @param content The builder to construct the form content.
     */
    override fun form(
        name: String,
        submitText: String,
        onSubmitted: (Map<String, String>) -> Unit,
        content: FormBuilder.() -> Unit
    ) {
        val config =
            FormBuilder(
                name = name,
                submitText = submitText,
                onSubmitted = onSubmitted
            ).apply { content() }
                .build()
        flows.add(flowOf(config))
    }
}
