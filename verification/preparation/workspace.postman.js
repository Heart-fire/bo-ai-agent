pm.test('准备空间返回浏览器隔离模式', function () {
  pm.response.to.have.status(200);
  pm.expect(pm.response.json().mode).to.equal('BROWSER_WORKSPACE');
});
pm.test('凭证不可被脚本读取且同站限制生效', function () {
  const cookie = pm.response.headers.get('Set-Cookie');
  pm.expect(cookie).to.include('HttpOnly');
  pm.expect(cookie).to.include('SameSite=Strict');
  pm.expect(cookie).to.include('Path=/api/ai/preparation');
});
pm.test('准备空间响应不允许缓存', function () {
  pm.expect(pm.response.headers.get('Cache-Control')).to.equal('no-store');
});
