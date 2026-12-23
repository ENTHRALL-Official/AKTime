// npm install --prefix <temp> --ignore-scripts docx-preview@0.3.6 playwright@1.56.1
// node core/files/tools/check-docx.cjs <temp> <chrome-headless-shell>
const fs = require("node:fs");
const path = require("node:path");
const dep = (...names) => path.resolve(process.argv[2],"node_modules", ...names);
const {chromium} = require(dep('playwright'));
const dir = path.resolve("core/files/build/test-output");
(async () => {
  const browser = await chromium.launch({ executablePath:process.argv[3], headless:true });
  try {
    const page = await browser.newPage({ viewport: {width:860,height:1120} });
    await page.route("**/*", route => route.abort());
    await page.setContent("<!doctype html><html lang='ru'><head><meta charset='utf-8'></head><body></body></html>");
    await page.addScriptTag({path:dep("jszip","dist","jszip.min.js")});
    await page.addScriptTag({path:dep("docx-preview","dist","docx-preview.min.js")});
    const result = await page.evaluate(async bytes => {
      await docx.renderAsync(Uint8Array.from(atob(bytes),c=>c.charCodeAt(0)), document.body,undefined,{useBase64URL:true});
      await document.fonts.ready;
      await Promise.all([...document.images].map(img=>img.decode()));
      const rows=[...document.querySelectorAll('table tr')];
      const dates=rows.slice(1).map(r=>r.cells[0].innerText.trim());
      if(rows.length!==65||rows.some(r=>r.cells.length!==4)||dates.includes("2026-02-03")||
        !dates.includes("2026-02-04")||!rows[rows.length-1].innerText.includes("Учебный тест 65")||
        !rows.some(r=>r.cells[3].innerText.includes("Нужна"))||document.images.length!==1)
        throw Error("Не все записи открылись в DOCX");
      return {rows:rows.length-1,images:document.images.length,pages:document.querySelectorAll("section.docx").length};
    },fs.readFileSync(path.join(dir,"test.docx")).toString("base64"));
    console.log(result);
    await page.screenshot({ path:path.join(dir,"docx-first.png") });
    await page.locator("img").first().screenshot({path:path.join(dir,"docx-image.png")});
    await page.pdf({path:path.join(dir,"docx-print.pdf"),format:"A4",preferCSSPageSize:true});
  } finally { await browser.close() }
})().catch(e=>{console.error(e);process.exitCode=1});
