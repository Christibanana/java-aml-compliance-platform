import {randomUUID} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {expect, test} from '@playwright/test';

test('独立报表中心的筛选、明细与 CSV 一致', async ({page}) => {
  await page.goto('/login');
  await page.getByRole('textbox', {name:'用户名'}).fill(process.env.AML_E2E_USERNAME!);
  await page.locator('input[type="password"]').fill(process.env.AML_E2E_PASSWORD!);
  await page.getByRole('button', {name:'登录'}).click();
  const token = await page.evaluate(() => localStorage.getItem('aml_token'));
  expect(token).toBeTruthy();
  const customerNo = `SYN-RPT-${randomUUID().slice(0, 10)}`;
  const created = await page.request.post('/api/customers', {
    headers:{Authorization:`Bearer ${token}`},
    data:{customerNo,customerType:'INDIVIDUAL',fullName:'Synthetic Report Customer',countryCode:'CN',riskLevel:'HIGH'}
  });
  expect(created.ok()).toBeTruthy();
  await page.getByRole('menuitem', {name:'统计报表中心'}).click();
  await expect(page.getByRole('heading', {name:'统计报表中心'})).toBeVisible();
  await expect(page.getByRole('row').filter({hasText:customerNo})).toBeVisible();
  const response = await page.request.get('/api/reports/center/CUSTOMER_RISK', {
    headers:{Authorization:`Bearer ${token}`},params:{riskLevel:'HIGH',page:0,size:20}
  });
  expect(response.ok()).toBeTruthy();
  const expected = await response.json();
  await page.locator('.filters .el-select').nth(1).click();
  await page.getByRole('option', {name:'高风险'}).click();
  await page.getByRole('button', {name:'查询'}).click();
  await expect(page.locator('.card strong').first()).toHaveText(String(expected.total));
  await expect(page.getByRole('row').filter({hasText:customerNo})).toBeVisible();
  const downloadPromise = page.waitForEvent('download');
  await page.getByRole('button', {name:'导出 CSV'}).click();
  const download = await downloadPromise;
  const csv = await readFile(await download.path(), 'utf8');
  expect(csv.startsWith('\uFEFF')).toBeTruthy();
  expect(csv).toContain(customerNo);
  expect(csv).toContain('客户编号');
  await page.screenshot({path:'../docs/optimization/screenshots/aml-up-006-report-center.png',fullPage:true});
});
