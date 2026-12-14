import { render } from "@testing-library/react";
import { expect, test } from "vitest";

import { App } from "./App";

test("renders the application name in the toolbar", () => {
  const { container } = render(<App />);
  expect(container.querySelector("ion-title")?.textContent).toBe("Enterprise Connect");
});
