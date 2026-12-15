import { registerPlugin } from "@capacitor/core";

import type { EcCallPlugin } from "./definitions";

/**
 * Native only. There is deliberately no web implementation: lock-screen calling cannot
 * work in a browser, so calls on the web reject with "not implemented".
 */
export const EcCall = registerPlugin<EcCallPlugin>("EcCall");

export * from "./definitions";
