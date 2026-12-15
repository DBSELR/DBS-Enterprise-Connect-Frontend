import { render, screen } from "@testing-library/react";
import { expect, test } from "vitest";

import { App } from "./App";

test("starts on the sign-in screen", () => {
  render(<App />);
  expect(screen.getByText("Sign in and register this phone")).toBeTruthy();
});
