import {test,expect} from '@playwright/test';
test('local catalog and D-pad navigation',async({page})=>{
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.goto('http://127.0.0.1:8731');
 await expect(page.locator('#home-shortcut-movie')).toBeVisible();
 await page.locator('#home-shortcut-movie').click();
 await expect(page.locator('.poster-grid [data-details]').first()).toBeVisible();
 await expect(page.locator('[data-cat="movie:1"]')).toBeVisible();
 await page.locator('[data-cat="movie:1"]').click();
 await expect(page.locator('#catalog-root')).toHaveAttribute('data-rendered-category','1');
 await expect(page.locator('.poster-grid [data-details]')).toHaveCount(36);
 const first=page.locator('[data-cat="movie:1"]');await first.focus();
 await page.keyboard.press('ArrowDown');
 await expect(page.locator('[data-cat="movie:2"]')).toBeFocused();
 await page.keyboard.press('Enter');
 await expect(page.locator('#catalog-root')).toHaveAttribute('data-rendered-category','2');
 await expect(page.locator('.poster-grid [data-details]')).toHaveCount(36);
 expect(errors).toEqual([]);
});
