package cn.kycraft.lattice.core.resource.lifecycle;

import java.util.concurrent.CompletionStage;

/**
 * A consumer that prepares routed resources before a generation can be published.
 */
public interface ResourceEntryPoint {
    /**
     * @return the routing and lifecycle contract for this consumer
     */
    EntryPointDescriptor descriptor();
    /**
     * Prepares resources without making them live. The coordinator invokes preparation after this
     * consumer's active dependencies have prepared. If preparation fails, release partial resources
     * not handed to the coordinator.
     *
     * @param batch the catalog and this entry point's routes; routes may be empty
     * @param context event, logical side, generation and executors for this invocation
     * @return a non-null stage that completes with a non-null prepared batch
     */
    CompletionStage<? extends PreparedConsumerBatch> prepare(ResourceBatch batch, InvocationContext context);
}
