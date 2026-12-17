package org.molgenis.emx2.fuzz;

import net.jqwik.api.lifecycle.AroundPropertyHook;
import net.jqwik.api.lifecycle.PropagationMode;
import net.jqwik.api.lifecycle.PropertyExecutionResult;
import net.jqwik.api.lifecycle.PropertyExecutor;
import net.jqwik.api.lifecycle.PropertyLifecycleContext;

/**
 * Runs every property with the seed given as {@code -Pseed=<seed>} to the {@code fuzz} task, so a
 * finding can be reproduced exactly.
 */
public class SeedFromSystemProperty implements AroundPropertyHook {

  private static final String SEED_PROPERTY = "fuzz.seed";

  @Override
  public PropagationMode propagateTo() {
    return PropagationMode.ALL_DESCENDANTS;
  }

  @Override
  public PropertyExecutionResult aroundProperty(
      PropertyLifecycleContext context, PropertyExecutor property) {
    String seed = System.getProperty(SEED_PROPERTY);
    if (seed != null) {
      context.attributes().setSeed(seed);
    }
    return property.execute();
  }
}
