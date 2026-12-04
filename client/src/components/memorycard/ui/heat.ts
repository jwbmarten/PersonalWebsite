/** The ramp step for a value out of 100. */
export function heatStep(value: number): number {
  if (value >= 95) return 5;
  if (value >= 85) return 4;
  if (value >= 75) return 3;
  if (value >= 60) return 2;
  if (value >= 40) return 1;
  return 0;
}
