import { describe, expect, it } from 'vitest';
import { serviceRootFromLocation } from '../utils/serviceRoot';

describe('serviceRootFromLocation：MCP 服务根', () => {
  it('standalone（/console/index.html）回到 origin', () => {
    expect(serviceRootFromLocation('http://127.0.0.1:5611', '/console/index.html'))
      .toBe('http://127.0.0.1:5611');
    expect(serviceRootFromLocation('http://127.0.0.1:5611', '/console/index.html'))
      .toBe('http://127.0.0.1:5611');
  });

  it('host（/quotehub/es/console/index.html）保留 context-path', () => {
    expect(serviceRootFromLocation('http://host:7788', '/quotehub/es/console/index.html'))
      .toBe('http://host:7788/quotehub/es');
    expect(serviceRootFromLocation('http://host:7788', '/quotehub/es/console/index.html'))
      .toBe('http://host:7788/quotehub/es');
  });

  it('根路径与普通 index 不产生尾斜杠', () => {
    expect(serviceRootFromLocation('http://host', '/')).toBe('http://host');
    expect(serviceRootFromLocation('http://host', '/index.html')).toBe('http://host');
  });
});
