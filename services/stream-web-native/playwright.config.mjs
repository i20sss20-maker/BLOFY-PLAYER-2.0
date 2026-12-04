import {defineConfig} from "@playwright/test";
export default defineConfig({testDir:"./browser-test",timeout:30000,workers:1,reporter:"list",use:{browserName:"chromium",channel:"chrome",serviceWorkers:"block",screenshot:"only-on-failure",trace:"retain-on-failure"},outputDir:"test-results"});
