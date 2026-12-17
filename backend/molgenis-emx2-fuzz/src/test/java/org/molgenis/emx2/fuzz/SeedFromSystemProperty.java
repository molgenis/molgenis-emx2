package org.molgenis.emx2.fuzz;

import net.jqwik.api.lifecycle.AroundPropertyHook;
import net.jqwik.api.lifecycle.PropagationMode;
import net.jqwik.api.lifecycle.PropertyExecutionResult;
import net.jqwik.api.lifecycle.PropertyExecutor;
import net.jqwik.api.lifecycle.PropertyLifecycleContext;

/** Applies the seed from {@code -Pseed=<seed>} to every property, so a finding can be rerun. */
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
