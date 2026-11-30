import { randomUUID } from 'node:crypto';
import { mkdirSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { expect, test, type APIRequestContext, type Page } from '@playwright/test';

const screenshots = resolve(process.cwd(), '../docs/optimization/screenshots');
const unique = () => randomUUID().replaceAll('-', '').slice(0, 16);

async function login(page: Page) {
  await page.goto('/login');
  await page.getByRole('textbox', { name: '用户名' }).fill(process.env.AML_E2E_USERNAME!);
  await page.locator('input[type="password"]').fill(process.env.AML_E2E_PASSWORD!);
  await page.getByRole('button', { name: '登录' }).click();
  await expect(page.getByRole('heading', { name: 'AML 统计仪表盘' })).toBeVisible();
}

async function capture(page: Page, name: string) {
  const path = resolve(screenshots, name);
  mkdirSync(dirname(path), { recursive: true });
  await page.screenshot({ path, fullPage: true, animations: 'disabled' });
}

async function createSyntheticAccount(request: APIRequestContext, token: string) {
  const id = unique();
  const headers = { Authorization: `Bearer ${token}` };
  const customerNo = `E2E-C-${id}`;
  const accountNo = `E2E-A-${id}`;
  const customerName = `Synthetic E2E ${id}`;
  const customer = await request.post('/api/customers', {
    headers,
    data: { customerNo, customerType: 'INDIVIDUAL', fullName: customerName,
      countryCode: 'CN', riskLevel: 'LOW' },
  });
  expect(customer.ok(), await customer.text()).toBeTruthy();
  const customerId = (await customer.json()).id as string;
  const submitted = await request.post(`/api/customers/${customerId}/kyc/submit`, {
    headers, data: { documentSummary: 'Synthetic masked identity summary' },
  });
  expect(submitted.ok(), await submitted.text()).toBeTruthy();
  const reviewed = await request.post(`/api/customers/${customerId}/kyc/review`, {
    headers, data: { decision: 'VERIFIED', reason: 'Synthetic data checked',
      expiresAt: new Date(Date.now() + 365 * 24 * 60 * 60 * 1000).toISOString() },
  });
  expect(reviewed.ok(), await reviewed.text()).toBeTruthy();
  expect((await reviewed.json()).current.status).toBe('VERIFIED');
  const account = await request.post('/api/accounts', {
    headers,
    data: { accountNo, currency: 'CNY', customerId, relationType: 'OWNER', ownershipPercent: 100 },
  });
  expect(account.ok(), await account.text()).toBeTruthy();
  return { customerNo, customerName, accountNo };
}

test('登录、进入仪表盘、退出登录', async ({ page }) => {
  await login(page);
  await expect(page.getByText('所有指标均由后端实时查询数据库')).toBeVisible();
  await capture(page, 'frontend-e2e-login-dashboard.png');
  await page.getByRole('button', { name: '退出' }).click();
  await expect(page).toHaveURL(/\/login$/);
  expect(await page.evaluate(() => localStorage.getItem('aml_token'))).toBeNull();
});

test('创建客户、创建账户、查询关联信息', async ({ page }) => {
  const id = unique();
  const customerNo = `E2E-C-${id}`;
  const accountNo = `E2E-A-${id}`;
  const customerName = `Synthetic E2E ${id}`;
  await login(page);
  await page.getByRole('menuitem', { name: '客户管理' }).click();
  await page.getByRole('button', { name: '新增客户' }).click();
  const customerDialog = page.getByRole('dialog', { name: '新增客户' });
  await customerDialog.getByRole('textbox', { name: '客户编号' }).fill(customerNo);
  await customerDialog.getByRole('textbox', { name: '客户名称' }).fill(customerName);
  await customerDialog.getByRole('button', { name: '保存' }).click();
  await expect(customerDialog).toBeHidden();
  await page.getByPlaceholder('客户编号或名称').fill(customerNo);
  await page.getByRole('button', { name: '查询' }).click();
  const customerRow = page.getByRole('row').filter({ hasText: customerNo });
  await expect(customerRow).toContainText(customerName);
  await customerRow.getByRole('button', { name: 'KYC' }).click();
  const kycDialog = page.getByRole('dialog', { name: new RegExp(`客户 KYC.*${customerName}`) });
  await kycDialog.getByPlaceholder('仅记录虚构或脱敏的核验摘要').fill('Synthetic masked identity summary');
  await kycDialog.getByRole('button', { name: '保存草稿' }).click();
  await expect(kycDialog).toContainText('DRAFT');
  await kycDialog.getByRole('button', { name: '提交审核' }).click();
  await expect(kycDialog).toContainText('PENDING');
  await kycDialog.getByPlaceholder('填写审核依据或退回原因').fill('Synthetic data checked');
  await kycDialog.getByRole('button', { name: '审核通过' }).click();
  await expect(kycDialog).toContainText('VERIFIED');
  await expect(page.locator('.el-message')).toHaveCount(0, { timeout: 10_000 });
  await kycDialog.locator('.el-dialog').evaluate(element => { element.scrollTop = 0; });
  await capture(page, 'frontend-e2e-kyc.png');
  await kycDialog.getByRole('button', { name: '发起 KYC 后续复核' }).click();
  await expect(kycDialog).toContainText('DRAFT');
  await kycDialog.getByRole('button', { name: 'Close' }).click();
  await customerRow.getByRole('button', { name: '查看账户' }).click();
  await expect(page.getByRole('heading', { name: '账户管理' })).toBeVisible();
  await page.getByRole('button', { name: '新增账户' }).click();
  const accountDialog = page.getByRole('dialog', { name: '新增账户' });
  await accountDialog.getByRole('textbox', { name: '账号' }).fill(accountNo);
  await accountDialog.getByRole('button', { name: '保存' }).click();
  await expect(accountDialog).toBeHidden();
  const accountRow = page.getByRole('row').filter({ hasText: accountNo });
  await expect(accountRow).toContainText(customerName);
  await expect(accountRow).toContainText('OWNER');
  await capture(page, 'frontend-e2e-customer-account.png');
});

test('KYC、模拟交易、默认三规则、预警与案件', async ({ page, request }) => {
  await login(page);
  const token = await page.evaluate(() => localStorage.getItem('aml_token'));
  expect(token).toBeTruthy();
  const { customerNo, customerName, accountNo } = await createSyntheticAccount(request, token!);
  const rulesResponse = await request.get('/api/rules', { headers: { Authorization: `Bearer ${token}` } });
  expect(rulesResponse.ok()).toBeTruthy();
  const rules = await rulesResponse.json() as Array<{ code: string; enabled: boolean; parameters: { amountThreshold?: number } }>;
  const r001 = rules.find(rule => rule.code === 'AML-R001');
  expect(r001?.enabled).toBe(true);
  const threshold = Number(r001?.parameters.amountThreshold);
  expect(threshold).toBeGreaterThan(0);
  expect(threshold).toBeLessThan(9_999_999);
  const externalId = `E2E-T-${unique()}`;
  const amount = (threshold + 1).toFixed(2);
  const csv = `externalId,accountNo,counterpartyAccount,direction,amount,currency,transactionTime,transactionType,description\n${externalId},${accountNo},SYNTHETIC-COUNTERPARTY,IN,${amount},CNY,${new Date().toISOString()},TRANSFER,E2E synthetic only\n`;

  await page.getByRole('menuitem', { name: '交易流水' }).click();
  await page.locator('input[type="file"]').setInputFiles({
    name: 'e2e-synthetic-transactions.csv', mimeType: 'text/csv', buffer: Buffer.from(csv, 'utf8'),
  });
  await page.getByRole('button', { name: '执行导入' }).click();
  await expect(page.locator('.import-result')).toContainText('成功 1');
  await expect(page.getByRole('row').filter({ hasText: externalId })).toBeVisible();

  await page.getByRole('menuitem', { name: '规则管理' }).click();
  const execution = page.waitForResponse(response => response.url().endsWith('/api/rules/execute') && response.request().method() === 'POST');
  await page.getByRole('button', { name: '执行规则检测' }).click();
  const executionResponse = await execution;
  expect(executionResponse.status()).toBe(200);
  const result = await executionResponse.json() as { rules: Array<{ code: string; newHits: number }> };
  expect(result.rules.map(rule => rule.code)).toEqual(['AML-R001', 'AML-R002', 'AML-R003']);
  expect(result.rules.find(rule => rule.code === 'AML-R001')?.newHits).toBeGreaterThanOrEqual(1);

  await page.getByRole('menuitem', { name: '预警中心' }).click();
  await page.getByPlaceholder('预警号 / 客户').fill(customerNo);
  await page.getByRole('button', { name: '查询' }).click();
  const alertRow = page.getByRole('row').filter({ hasText: 'AML-R001' });
  await expect(alertRow).toContainText(customerName);
  await alertRow.click();
  const drawer = page.getByRole('dialog', { name: '预警审核' });
  await expect(drawer).toContainText(externalId);
  await expect(drawer).toContainText('单笔金额');
  await expect(drawer).toContainText('当时规则参数');
  await expect(drawer).toContainText(amount);
  await expect(page.locator('.el-message')).toHaveCount(0, { timeout: 10_000 });
  await capture(page, 'frontend-e2e-r001-alert.png');
  await drawer.getByRole('button', { name: '开始审核' }).click();
  const reviewDialog = page.getByRole('dialog', { name: '开始审核' });
  await reviewDialog.getByRole('textbox').fill('Synthetic alert reviewed');
  await reviewDialog.getByRole('button', { name: 'OK' }).click();
  await expect(drawer.getByRole('button', { name: '升级案件' })).toBeVisible();
  await drawer.getByRole('button', { name: '升级案件' }).click();
  const caseTitle = `Synthetic investigation ${unique()}`;
  const escalateDialog = page.getByRole('dialog', { name: '升级案件' });
  await escalateDialog.getByRole('textbox').fill(caseTitle);
  await escalateDialog.getByRole('button', { name: 'OK' }).click();
  const opinionDialog = page.getByRole('dialog', { name: '升级意见' });
  await opinionDialog.getByRole('textbox').fill('Synthetic alert requires investigation');
  await opinionDialog.getByRole('button', { name: 'OK' }).click();
  await page.getByRole('menuitem', { name: '案件管理' }).click();
  await page.getByPlaceholder('案件号 / 标题').fill(caseTitle);
  await page.getByRole('button', { name: '查询' }).click();
  const caseRow = page.getByRole('row').filter({ hasText: caseTitle });
  await expect(caseRow).toBeVisible();
  await caseRow.click();
  await expect(page.getByRole('dialog', { name: '案件调查工作台' })).toContainText('AML-R001');
  await capture(page, 'frontend-e2e-case.png');
  await page.getByRole('dialog', { name: '案件调查工作台' }).getByRole('button', { name: 'Close' }).click();
  await page.getByRole('menuitem', { name: '个人工作台' }).click();
  await expect(page.getByRole('heading', { name: '预警与案件工作台' })).toBeVisible();
  await page.getByText('今日已处理').click();
  await expect(page.getByRole('row').filter({ hasText: caseTitle })).toBeVisible();
  await capture(page, 'aml-up-004-workbench.png');
});
