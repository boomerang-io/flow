/**
 * The "Elevated privileges" task setting. The form carries it as one flat Formik boolean beside
 * the task's params; the node carries it as `elevated: true`, and off saves as an absent field.
 * A node can only raise a task: a template that is elevated runs elevated whatever the node says.
 */
export const ELEVATED_KEY = "elevated";
export const ELEVATED_KEYS = [ELEVATED_KEY];

export const ELEVATED_LABEL = "Elevated privileges";
export const ELEVATED_HELPER_TEXT =
  "The task runs as root-capable with privilege escalation allowed. Where it runs (a sandboxed VM, a plain container, or refused) is decided by this install's dispatcher.";
export const ELEVATED_BY_TEMPLATE_HELPER_TEXT = "This task always runs elevated: its template requires it.";

export function elevatedInitialValues(elevated?: boolean) {
  return { [ELEVATED_KEY]: Boolean(elevated) };
}

/** Pull the elevated flag off a submitted form record; `elevated` is undefined (absent) unless on. */
export function splitElevatedValues<T extends Record<string, any>>(
  values: T,
): { elevated: true | undefined; rest: Omit<T, typeof ELEVATED_KEY> } {
  const { [ELEVATED_KEY]: elevated, ...rest } = values;
  return { elevated: elevated ? true : undefined, rest };
}
