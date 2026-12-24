type LayoutStep = () => void;

const queued = new Map<object, LayoutStep[]>();
let flushQueued = false;

export function scheduleLayoutSteps(owner: object, steps: LayoutStep[]) {
  queued.set(owner, steps);
  if (!flushQueued) {
    flushQueued = true;
    setTimeout(runStepByStep);
  }
}

function runStepByStep() {
  flushQueued = false;
  const batch = [...queued.values()];
  queued.clear();
  const stepCount = Math.max(0, ...batch.map((steps) => steps.length));
  for (let step = 0; step < stepCount; step++) {
    batch.forEach((steps) => steps[step]?.());
  }
}
