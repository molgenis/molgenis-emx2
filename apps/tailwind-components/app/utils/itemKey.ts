const keys = new WeakMap<object, number>();
let lastKey = 0;

export function itemKey(item: object): number {
  const key = keys.get(item) ?? ++lastKey;
  keys.set(item, key);
  return key;
}
