import { elevatedInitialValues, splitElevatedValues } from "./elevated";

describe("elevated task setting", () => {
  it("round-trips: a node that raises saves elevated and loads it back on", () => {
    const { elevated, rest } = splitElevatedValues({ taskName: "build", ...elevatedInitialValues(true) });
    expect(elevated).toBe(true);
    expect(rest).toEqual({ taskName: "build" });
    expect(elevatedInitialValues(elevated)).toEqual({ elevated: true });
  });

  it("saves off as absent, not false", () => {
    expect(splitElevatedValues({ elevated: false }).elevated).toBeUndefined();
    expect(elevatedInitialValues(undefined)).toEqual({ elevated: false });
  });
});
