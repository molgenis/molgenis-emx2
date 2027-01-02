export const MIN_PIE_HEIGHT = 96;
const MIN_LEGEND_HEIGHT = 48;

interface IPieRoom {
  areaRoom: number;
  chrome: number;
  legend: number;
  widthCap: number;
}

export function pieLayout({ areaRoom, chrome, legend, widthCap }: IPieRoom) {
  const legendMax = Math.max(
    MIN_LEGEND_HEIGHT,
    areaRoom - MIN_PIE_HEIGHT - chrome
  );
  const fit = Math.min(
    areaRoom - chrome - Math.min(legend, legendMax),
    widthCap
  );
  return { pieHeight: Math.max(MIN_PIE_HEIGHT, Math.round(fit)), legendMax };
}
