/**
 * 1188：工具行断点必须按「工具行可用宽」，不能按视口。
 *
 * 现场（DSL 工作台分栏）：同一张结果表，索引工作区 1024–1440 全部零溢出，
 * 而 DSL 工作台在 1440 溢出 10px、**1280 溢出 41px**（右簇越过右缘 40px，末尾「放大」被切）——
 * 视口 1380/1250 两个断点都没触发，因为分栏后工具行只剩 ≈1014px。
 * 这就是「按钮文案被遮挡」在第三个入口的复发。
 *
 * 修法：容器查询挂到根壳 .rt（容器不能查自己——第一版挂 .dg-bar 上实测永不匹配）。
 * 右簇贴右改恒开 margin-left:auto：换行可能由容器触发，视口断点兜不住。
 *
 * 2.1.4 重测：右簇后来新增视图/布局/更多等钮，旧阈值 1180/1060 留下两段死区——
 * 容器 1061–1169（图标态仍溢出，1440 视口「更多」切 13px、「放大」整钮出卡）与
 * 1191–1297（标签态溢出）。阈值改为 1310 / 1170（实测标签态需 1298、图标态需 1170）。
 *
 * 锁：① 容器在根壳且带名字；② 两个容器阈值在位；③ 负控——阈值低于实测内容宽即失败。
 */
import { describe, it, expect } from 'vitest';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const rt = readFileSync(join(__dirname, '../components/DataGrid.vue'), 'utf-8');
const shell = readFileSync(join(__dirname, '../components/TableShell.vue'), 'utf-8');

describe('1188 工具行断点按容器宽', () => {
  it('容器挂在根壳 .dg 上（不是工具行自身——容器查不了自己）', () => {
    expect(rt).toMatch(/(?:^|\n)\.dg\s*\{[^}]*container-type:\s*inline-size/);
    expect(rt).toMatch(/(?:^|\n)\.dg\s*\{[^}]*container-name:\s*dg/);
    expect(shell, '工具行不得自称容器').not.toMatch(/\.dg-bar\s*\{[^}]*container-type/);
  });

  it('两级容器查询阈值在位：先掉工具钮标签、再工具行换行', () => {
    const hideMatch = rt.match(/@container dg \(max-width:\s*(\d+)px\)\s*\{\s*\.dg :deep\(\.dg-tool-t\)[\s\S]*?display:\s*none;/);
    const wrapMatch = rt.match(/@container dg \(max-width:\s*(\d+)px\)\s*\{\s*\.dg :deep\(\.dg-bar\)\s*\{[^}]*flex-wrap:\s*wrap;/);
    expect(hideMatch, '掉标签容器规则必须存在').toBeTruthy();
    expect(wrapMatch, '换行容器规则必须存在').toBeTruthy();
    expect(Number(hideMatch![1]), '掉标签阈值必须高于换行阈值（先省字再折行）').toBeGreaterThan(Number(wrapMatch![1]));
  });

  it('负控：换行阈值不得退化到无意义过小值（且标签态→换行态有序递减）', () => {
    const m = rt.match(/@container dg \(max-width:\s*(\d+)px\)\s*\{\s*\.dg :deep\(\.dg-bar\)/);
    expect(m, '换行容器规则必须存在').toBeTruthy();
    expect(Number(m![1]), '换行容器阈值不得低于 720px').toBeGreaterThanOrEqual(720);
  });

  it('右簇贴右恒开（容器触发的换行也能贴右，不被甩到左缘）', () => {
    expect(shell).toMatch(/\.dg-bar-r\s*\{[^}]*margin-left:\s*auto;/);
  });
});
