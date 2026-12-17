package org.molgenis.emx2.fuzz.finding;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.jqwik.api.lifecycle.AroundPropertyHook;
import net.jqwik.api.lifecycle.FalsifiedSample;
import net.jqwik.api.lifecycle.PropagationMode;
import net.jqwik.api.lifecycle.PropertyExecutionResult;
import net.jqwik.api.lifecycle.PropertyExecutor;
import net.jqwik.api.lifecycle.PropertyLifecycleContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes a Markdown report to {@code build/fuzz-findings/} for every property that fails, and logs
 * one line pointing to it. The report holds what is needed to understand and rerun the failure
 * without the console output: the seed, the shrunk and original sample, and the error.
 */
public class WriteFindingOnFailure implements AroundPropertyHook {

  private static final Logger logger = LoggerFactory.getLogger(WriteFindingOnFailure.class);
  private static final Path FINDINGS_DIRECTORY = Path.of("build", "fuzz-findings");
  private static final int MAX_CAUSE_LENGTH = 100;

  @Override
  public PropagationMode propagateTo() {
    return PropagationMode.ALL_DESCENDANTS;
  }

  @Override
  public PropertyExecutionResult aroundProperty(
      PropertyLifecycleContext context, PropertyExecutor property) {
    PropertyExecutionResult result = property.execute();
    if (result.status() != PropertyExecutionResult.Status.FAILED) {
      return result;
    }

    String propertyName =
        context.containerClass().getSimpleName() + "." + context.targetMethod().getName();
    String seed = result.seed().orElse("unknown");
    Path file = FINDINGS_DIRECTORY.resolve(propertyName + "-" + seed + ".md");

    try {
      Files.createDirectories(FINDINGS_DIRECTORY);
      Files.writeString(file, report(propertyName, seed, result));
      logger.warn("Finding: {} ({}) -> {}", propertyName, cause(result), file.toAbsolutePath());
    } catch (IOException e) {
      logger.error("Could not write finding for {} to {}", propertyName, file, e);
    }
    return result;
  }

  private static String report(String propertyName, String seed, PropertyExecutionResult result) {
    String shrunkSample = sample(result.falsifiedParameters().orElse(List.of()));
    String originalSample =
        sample(result.originalSample().map(FalsifiedSample::parameters).orElse(List.of()));
    String error = result.throwable().map(WriteFindingOnFailure::stackTrace).orElse("none");

    return """
        # Finding: %s

        - Seed: `%s`
        - Rerun: `./gradlew :backend:molgenis-emx2-fuzz:fuzz -Pseed=%s --tests '*%s'`

        ## Shrunk sample

        ```
        %s
        ```

        ## Original sample

        ```
        %s
        ```

        ## Error

        ```
        %s
        ```
        """
        .formatted(
            propertyName,
            seed,
            seed,
            propertyName.substring(0, propertyName.indexOf('.')),
            shrunkSample,
            originalSample,
            error);
  }

  private static String sample(List<Object> parameters) {
    StringBuilder text = new StringBuilder();
    for (Object parameter : parameters) {
      text.append(parameter).append('\n');
    }
    return text.toString().strip();
  }

  /** The start of the error message, short enough for one log line. */
  private static String cause(PropertyExecutionResult result) {
    String message = result.throwable().map(Throwable::getMessage).orElse("no message");
    String firstLine = message.lines().findFirst().orElse("");
    if (firstLine.length() > MAX_CAUSE_LENGTH) {
      return firstLine.substring(0, MAX_CAUSE_LENGTH) + "...";
    }
    return firstLine;
  }

  private static String stackTrace(Throwable throwable) {
    StringWriter text = new StringWriter();
    throwable.printStackTrace(new PrintWriter(text));
    return text.toString().strip();
  }
}
