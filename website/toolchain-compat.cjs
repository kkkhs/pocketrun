const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {createRequire} = require('node:module');
const {pathToFileURL} = require('node:url');

function readPkgVersion(parentRequire, pkgName) {
  let dir = path.dirname(parentRequire.resolve(pkgName));
  while (true) {
    const candidate = path.join(dir, 'package.json');
    if (fs.existsSync(candidate)) {
      const pkg = JSON.parse(fs.readFileSync(candidate, 'utf8'));
      if (pkg.name === pkgName) return pkg.version;
    }
    const parent = path.dirname(dir);
    if (parent === dir) {
      throw new Error(`Could not locate package.json for ${pkgName}`);
    }
    dir = parent;
  }
}

// Scoped overrides fix upstream advisories without changing Docusaurus.
// Their parent ranges lag patched roots; check the APIs those parents use.
(async () => {
  const coreRequire = createRequire(require.resolve('@docusaurus/core/package.json'));
  const copyRequire = createRequire(require.resolve('copy-webpack-plugin/package.json'));
  const cssRequire = createRequire(require.resolve('css-minimizer-webpack-plugin/package.json'));
  const sockRequire = createRequire(require.resolve('sockjs/package.json'));
  const fayeRequire = createRequire(sockRequire.resolve('faye-websocket/package.json'));
  const execaRequire = createRequire(coreRequire.resolve('execa/package.json'));
  const utilsRequire = createRequire(coreRequire.resolve('@docusaurus/utils'));
  const docsPluginRequire = createRequire(require.resolve('@docusaurus/plugin-content-docs'));
  const bundleAnalyzerRequire = createRequire(coreRequire.resolve('webpack-bundle-analyzer'));
  const wdsRequire = createRequire(coreRequire.resolve('webpack-dev-server/package.json'));
  const htmlWebpackRequire = createRequire(coreRequire.resolve('html-webpack-plugin/package.json'));
  const prettyErrorRequire = createRequire(htmlWebpackRequire.resolve('pretty-error/package.json'));
  const renderkidRequire = createRequire(prettyErrorRequire.resolve('renderkid/package.json'));
  const svgrRequire = createRequire(require.resolve('@docusaurus/plugin-svgr/package.json'));
  const svgrWebpackRequire = createRequire(svgrRequire.resolve('@svgr/webpack/package.json'));
  const svgoPluginRequire = createRequire(svgrWebpackRequire.resolve('@svgr/plugin-svgo/package.json'));
  const svgoRequire = createRequire(svgoPluginRequire.resolve('svgo/package.json'));
  const svgoCssSelectRequire = createRequire(svgoRequire.resolve('css-select'));
  const cheerioRequire = createRequire(require.resolve('cheerio'));
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'pocketrun-toolchain-'));
  try {
    assert.equal(coreRequire('tinypool/package.json').version, '2.1.2');
    const {default: Tinypool} = await import(pathToFileURL(coreRequire.resolve('tinypool')).href);
    const worker = path.join(temp, 'worker.mjs');
    fs.writeFileSync(worker, 'export default task => ({value: task * 2, workerId: process.__tinypool_state__.workerId});\n');
    const pool = new Tinypool({
      filename: worker,
      minThreads: 2,
      maxThreads: 2,
      concurrentTasksPerWorker: 1,
      runtime: 'worker_threads',
      isolateWorkers: false,
      workerData: {params: {}},
      maxMemoryLimitBeforeRecycle: undefined,
      resourceLimits: {},
    });
    try {
      const result = await pool.run(21);
      assert.equal(result.value, 42);
      assert(Number.isInteger(result.workerId));
    } finally {
      await pool.destroy();
    }

    for (const parentRequire of [copyRequire, cssRequire]) {
      assert.equal(parentRequire('serialize-javascript/package.json').version, '7.1.3');
      assert.equal(typeof parentRequire('serialize-javascript'), 'function');
    }
    const webpack = copyRequire('webpack');
    const CopyPlugin = require('copy-webpack-plugin');
    fs.writeFileSync(path.join(temp, 'entry.js'), '');
    fs.writeFileSync(path.join(temp, 'owned.txt'), 'owned');
    const compiler = webpack({
      mode: 'none',
      context: temp,
      entry: './entry.js',
      output: {path: path.join(temp, 'output')},
      plugins: [new CopyPlugin({patterns: [{
        from: 'owned.txt',
        to: 'owned.txt',
        transform: {
          transformer: content => Buffer.from(content.toString().toUpperCase()),
          cache: {keys: {check: 'toolchain'}},
        },
      }]})],
    });
    try {
      await new Promise((resolve, reject) => compiler.run((error, stats) => {
        if (error) reject(error);
        else if (stats.hasErrors()) reject(new Error(stats.toString('errors-only')));
        else resolve();
      }));
      assert.equal(fs.readFileSync(path.join(temp, 'output/owned.txt'), 'utf8'), 'OWNED');
    } finally {
      await new Promise((resolve, reject) => compiler.close(error => error ? reject(error) : resolve()));
    }

    // The real CSS worker evaluates only this owned, constant test input.
    const result = await cssRequire('./dist/minify.js').transform(cssRequire('serialize-javascript')({
      name: 'owned.css',
      input: 'a{color:red}',
      minimizer: {
        implementation: async function(inputs, _map, options) {
          return {code: Object.values(inputs)[0].replace('red', options.color)};
        },
        options: {color: 'blue'},
      },
    }));
    assert.equal(result.outputs[0].code, 'a{color:blue}');

    require('sockjs');
    assert.equal(sockRequire('uuid/package.json').version, '11.1.1');
    assert.match(sockRequire('uuid').v4(), /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);

    // websocket-driver@0.8.3 via sockjs and faye-websocket
    assert.equal(readPkgVersion(sockRequire, 'websocket-driver'), '0.8.3');
    assert.equal(readPkgVersion(fayeRequire, 'websocket-driver'), '0.8.3');
    const wsServerDriver = sockRequire('websocket-driver').server();
    assert.equal(typeof wsServerDriver.start, 'function');
    assert.equal(typeof wsServerDriver.text, 'function');

    // cross-spawn@7.1.2 via execa
    assert.equal(readPkgVersion(execaRequire, 'cross-spawn'), '7.1.2');
    const crossSpawnResult = execaRequire('cross-spawn').sync(
      process.execPath,
      ['-e', 'process.stdout.write("cross-spawn-ok")'],
      {encoding: 'utf8'},
    );
    assert.equal(crossSpawnResult.status, 0);
    assert.equal(crossSpawnResult.stdout, 'cross-spawn-ok');

    // http-proxy-middleware@2.0.12 via webpack-dev-server
    assert.equal(readPkgVersion(wdsRequire, 'http-proxy-middleware'), '2.0.12');
    const proxyMiddleware = wdsRequire('http-proxy-middleware').createProxyMiddleware({
      target: 'http://127.0.0.1:8080',
      changeOrigin: false,
      logLevel: 'silent',
    });
    assert.equal(typeof proxyMiddleware, 'function');

    // pretty-error -> renderkid -> css-select@7.0.0 -> domutils@4.1.2
    assert.equal(readPkgVersion(renderkidRequire, 'css-select'), '7.0.0');
    const renderkidCssSelectRequire = createRequire(renderkidRequire.resolve('css-select'));
    assert.equal(readPkgVersion(renderkidCssSelectRequire, 'domutils'), '4.1.2');
    const PrettyError = htmlWebpackRequire('pretty-error');
    const renderedError = new PrettyError().render(new Error('toolchain pretty-error probe'));
    assert.match(renderedError, /toolchain pretty-error probe/);
    const htmlWebpackErrors = htmlWebpackRequire('./lib/errors.js');
    assert.match(
      htmlWebpackErrors(new Error('toolchain html-webpack-plugin probe'), temp).toString(),
      /toolchain html-webpack-plugin probe/,
    );

    // svgo -> css-select -> domutils@4.1.2 (exercised by @docusaurus/plugin-svgr)
    assert.equal(readPkgVersion(svgoCssSelectRequire, 'domutils'), '4.1.2');
    const optimizedSvg = svgoPluginRequire('svgo').optimize(
      '<svg xmlns="http://www.w3.org/2000/svg"><style>.a{fill:red}</style><rect class="a" width="10" height="10"/></svg>',
    );
    assert.match(optimizedSvg.data, /fill:red/);

    // js-yaml@4.3.3 via @docusaurus/utils and @docusaurus/plugin-content-docs
    assert.equal(readPkgVersion(utilsRequire, 'js-yaml'), '4.3.3');
    assert.equal(readPkgVersion(docsPluginRequire, 'js-yaml'), '4.3.3');
    const jsYaml = utilsRequire('js-yaml');
    const parsedYaml = jsYaml.load('title: PocketRun\nitems:\n  - a\n  - b\n');
    assert.deepEqual(parsedYaml, {title: 'PocketRun', items: ['a', 'b']});
    assert.match(jsYaml.dump(parsedYaml), /title: PocketRun/);

    // ws@7.5.16 via webpack-bundle-analyzer and ws@8.23.4 via webpack-dev-server
    assert.equal(readPkgVersion(bundleAnalyzerRequire, 'ws'), '7.5.16');
    const Ws7 = bundleAnalyzerRequire('ws');
    assert.equal(typeof Ws7, 'function');
    const ws7Server = new Ws7.Server({noServer: true});
    assert.equal(typeof ws7Server.handleUpgrade, 'function');
    ws7Server.close();

    assert.equal(readPkgVersion(wdsRequire, 'ws'), '8.23.4');
    const Ws8 = wdsRequire('ws');
    assert.equal(typeof Ws8, 'function');
    const ws8Server = new Ws8.WebSocketServer({noServer: true});
    assert.equal(typeof ws8Server.handleUpgrade, 'function');
    ws8Server.close();

    // Unused transitive blog-feed dependency (@docusaurus/theme-classic -> plugin-content-blog -> cheerio)
    assert.equal(readPkgVersion(cheerioRequire, 'parse5'), '8.1.1');
    assert.equal(readPkgVersion(cheerioRequire, 'domutils'), '4.1.2');

    console.log(
      'Toolchain compatibility passed: pooled SSG API, copy cache, CSS worker options, ' +
      'SockJS UUID v4 / websocket-driver 0.8.3, cross-spawn 7.1.2, http-proxy-middleware 2.0.12, ' +
      'js-yaml 4.3.3, ws 7.5.16 / 8.23.4, pretty-error/renderkid + svgo with domutils 4.1.2, parse5 8.1.1.',
    );
  } finally {
    fs.rmSync(temp, {recursive: true, force: true});
  }
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
