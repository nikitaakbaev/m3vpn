import { expect, test } from "@playwright/test";

test("home quick list is ordered by latency", async ({ page }) => {
  await page.goto("/#home");
  await expect(page.getByRole("heading", { name: "Главная", exact: true })).toBeVisible();

  const rows = page.locator(".quick-card .server-item");
  await expect(rows).toHaveCount(5);
  const metas = await rows.locator(".server-item__meta").allTextContents();
  const latency = metas.map((text) => Number(/(\d+)\s*ms/.exec(text)?.[1] ?? Infinity));
  expect(latency.every(Number.isFinite)).toBe(true);
  expect(latency).toEqual([...latency].sort((left, right) => left - right));
  expect(latency[0]).toBeLessThanOrEqual(52);
});

test("split tunneling tab filters, selects and clears apps", async ({ page }) => {
  await page.goto("/#split");
  await expect(
    page.getByRole("heading", { name: "Раздельный туннель" }),
  ).toBeVisible();

  const search = page.getByPlaceholder("Найти приложение");
  await search.fill("telegram");
  await expect(page.getByRole("checkbox")).toHaveCount(1);
  await page.getByRole("checkbox", { name: /Telegram/ }).click();
  await expect(page.locator(".split-selected")).toContainText("Telegram");

  await search.fill("firefox");
  await page.getByRole("checkbox", { name: /Firefox/ }).click();
  await expect(page.locator(".split-selected")).toContainText("Firefox");

  await page.getByRole("button", { name: "Снять все" }).click();
  await expect(page.locator(".split-selected")).toHaveCount(0);
});

test("settings controls stay content sized and diagnostics can be created", async ({
  page,
}) => {
  await page.goto("/#settings");
  await expect(page.getByRole("heading", { name: "Настройки" })).toBeVisible();

  const theme = page.getByRole("radiogroup", { name: "Тема" });
  const box = await theme.boundingBox();
  expect(box).not.toBeNull();
  expect(box?.width ?? 0).toBeLessThan(460);

  const light = page.getByRole("radio", { name: "Светлая" });
  await light.click();
  await expect(light).toHaveAttribute("aria-checked", "true");

  await page.getByRole("button", { name: "Создать отчёт" }).click();
  await expect(page.getByRole("status")).toContainText("Отчёт сохранён");
});

test("routing selects use the shared input style", async ({ page }) => {
  await page.goto("/#routing");
  const source = page.getByLabel("Источник");
  await expect(source).toHaveClass(/m3-select/);
  const size = await source.boundingBox();
  expect(Math.round(size?.height ?? 0)).toBe(44);
});

test("segmented controls support arrow keys", async ({ page }) => {
  await page.goto("/#settings");
  const theme = page.getByRole("radiogroup", { name: "Тема" });
  await theme.getByRole("radio", { name: "Системная" }).focus();
  await page.keyboard.press("ArrowRight");
  await expect(page.getByRole("radio", { name: "Светлая" })).toHaveAttribute(
    "aria-checked",
    "true",
  );
});
