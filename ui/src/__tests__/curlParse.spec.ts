/**
 * W6 Task 3：parseCurl 纯函数硬契约——curl 命令文本 → {method,path,body}。
 * 仅解析形态（不校验语义）；识别不了返回 null（调用方提示不动手）。
 * 覆盖：基础 GET / -X+单引号 body / 双引号转义 body + -H 跳过 / 无 -X 有 -d 落 POST（curl 语义）/
 *       反斜杠续行拍平 / --compressed -k -u 跳过 / 非 curl 文本 null。
 */
import { describe, it, expect } from 'vitest';
import { parseCurl } from '../utils/curlParse';

describe('parseCurl', () => {
  it('基础 GET', () => {
    expect(parseCurl('curl http://localhost:9200/_cat/indices?v')).toEqual(
      { method: 'GET', path: '/_cat/indices?v', body: '' });
  });
  it('-X PUT + -d body（单引号）', () => {
    const r = parseCurl(`curl -X PUT 'http://es:9200/my-index' -d '{"settings":{"number_of_shards":1}}'`);
    expect(r).toEqual({ method: 'PUT', path: '/my-index', body: '{"settings":{"number_of_shards":1}}' });
  });
  it('双引号 body + -H 头跳过', () => {
    const r = parseCurl('curl -X POST "http://es:9200/idx/_search" -H "Content-Type: application/json" -d "{\\"query\\":{\\"match_all\\":{}}}"');
    expect(r?.method).toBe('POST'); expect(r?.path).toBe('/idx/_search');
    expect(r?.body).toBe('{"query":{"match_all":{}}}');
  });
  it('无 -X 有 -d → POST（curl 语义）', () => {
    expect(parseCurl('curl http://es:9200/idx/_doc -d "{}"')?.method).toBe('POST');
  });
  it('反斜杠续行拍平', () => {
    const r = parseCurl('curl -X GET \\\n  "http://es:9200/idx/_search"');
    expect(r?.path).toBe('/idx/_search');
  });
  it('--compressed / -k / -u 跳过', () => {
    const r = parseCurl(`curl --compressed -k -u admin:pass "https://es:9200/_cluster/health"`);
    expect(r).toEqual({ method: 'GET', path: '/_cluster/health', body: '' });
  });
  it('非 curl 文本 → null', () => {
    expect(parseCurl('GET /_search')).toBeNull();
    expect(parseCurl('')).toBeNull();
  });

  it('连写短参数与等号长参数：-XDELETE/-XPUT/-XPOST/-d/-H/-u/--request=/--data*=/--header=/--user=/--url=', () => {
    expect(parseCurl('curl -XDELETE "http://es:9200/my-index"')).toEqual(
      { method: 'DELETE', path: '/my-index', body: '' });
    expect(parseCurl('curl -XPUT "http://es:9200/my-index" -H"Content-Type: application/json" -d\'{"a":1}\'')).toEqual(
      { method: 'PUT', path: '/my-index', body: '{"a":1}' });
    expect(parseCurl('curl -XPOST -uadmin:secret "http://es:9200/idx/_refresh"')).toEqual(
      { method: 'POST', path: '/idx/_refresh', body: '' });
    expect(parseCurl('curl -XPOST "http://es:9200/idx/_search" -d"{\\"q\\":1}"')).toEqual(
      { method: 'POST', path: '/idx/_search', body: '{"q":1}' });
    expect(parseCurl(`curl --request=PUT --header="Content-Type: application/json" --user=es:pw --data='{"k":1}' "http://es:9200/idx"`)).toEqual(
      { method: 'PUT', path: '/idx', body: '{"k":1}' });
    expect(parseCurl(`curl --request=DELETE --url=http://es:9200/idx/_doc/1`)).toEqual(
      { method: 'DELETE', path: '/idx/_doc/1', body: '' });
    expect(parseCurl(`curl --data-raw='{"q":"raw"}' http://es:9200/idx/_search`)).toEqual(
      { method: 'POST', path: '/idx/_search', body: '{"q":"raw"}' });
  });

  it("POSIX 单引号转义 '\\'' 拼接（含空格与多行）", () => {
    const cmd = `curl -X POST 'http://es:9200/idx/_search' -d '{"q":"it'\\''s ok"}'`;
    expect(parseCurl(cmd)).toEqual({
      method: 'POST',
      path: '/idx/_search',
      body: '{"q":"it\'s ok"}',
    });
    const multi = "curl -X POST 'http://es:9200/idx/_search' \\\n  -d '{\n  \"q\": \"it'\\''s\\nok\"\n}'";
    expect(parseCurl(multi)).toEqual({
      method: 'POST',
      path: '/idx/_search',
      body: '{\n  "q": "it\'s\\nok"\n}',
    });
  });

  it('常见带值 flag 跳过参数值，不误当成 URL', () => {
    const cmd = [
      'curl',
      '--cacert /etc/es/ca.crt',
      '--cert /etc/es/client.crt',
      '--key /etc/es/client.key',
      '-m 30',
      '--max-time 60',
      '--connect-timeout 5',
      '-x http://proxy.local:8080',
      '--proxy http://proxy.local:8081',
      '-b "sid=abc"',
      '--cookie "token=xyz"',
      '-o /tmp/resp.json',
      '--output /tmp/resp2.json',
      '-F "file=@a.txt"',
      '--form "k=v"',
      '-X PUT',
      '"https://es.prod:9200/orders/_settings"',
      '-d \'{"index":{"number_of_replicas":1}}\'',
    ].join(' ');
    expect(parseCurl(cmd)).toEqual({
      method: 'PUT',
      path: '/orders/_settings',
      body: '{"index":{"number_of_replicas":1}}',
    });
  });

  it('未闭合引号返回 null（不截断吃进垃圾路径）', () => {
    expect(parseCurl('curl -XGET "http://es:9200/_cat/indices')).toBeNull();
    expect(parseCurl("curl -XGET 'http://es:9200/_cat/indices")).toBeNull();
  });

  it('根路径带查询参数与 -I/--head 语义', () => {
    expect(parseCurl('curl "http://localhost:9200?pretty"')).toEqual(
      { method: 'GET', path: '/?pretty', body: '' });
    expect(parseCurl('curl -I "http://localhost:9200/my-index"')).toEqual(
      { method: 'HEAD', path: '/my-index', body: '' });
  });
});
