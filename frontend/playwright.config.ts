import { defineConfig } from '@playwright/test';

/** Uses a separate backend with an in-memory database, never the development data. */
export default defineConfig({
  testDir: './e2e',
  workers: 1,
  fullyParallel: false,
  timeout: 60_000,
  use: {
    baseURL: 'http://127.0.0.1:4201',
    channel: 'chrome',
    trace: 'retain-on-failure',
  },
  // Management tests reuse the session of the seeded demo manager.
  projects: [
    { name: 'setup', testMatch: /auth\.setup\.ts/ },
    {
      name: 'chrome',
      dependencies: ['setup'],
      use: {
        storageState: 'test-results/.auth/manager.json',
        // Matches the fixed XSRF-TOKEN cookie from e2e/auth.setup.ts for direct API calls.
        extraHTTPHeaders: { 'X-XSRF-TOKEN': 'e2e-csrf-token' },
      },
    },
  ],
  webServer: [
    {
      command: `${process.platform === 'win32' ? 'mvnw.cmd' : './mvnw'} -B -ntp spring-boot:run "-Dspring-boot.run.profiles=cart-demo,demo-accounts" "-Dspring-boot.run.arguments=--server.port=18080 --spring.datasource.url=jdbc:h2:mem:menu-e2e --spring.jpa.hibernate.ddl-auto=create-drop --gig.ai.url=http://127.0.0.1:18081/ --gig.ai.model=e2e --gig.invitation-url=http://127.0.0.1:4201/invitation --logging.file.name=target/e2e.log"`,
      cwd: '../backend',
      url: 'http://127.0.0.1:18080/api/menus',
      timeout: 120_000,
    },
    {
      command: `"${process.execPath}" node_modules/@angular/cli/bin/ng.js serve --host 127.0.0.1 --port 4201 --proxy-config e2e/proxy.conf.json`,
      url: 'http://127.0.0.1:4201',
      timeout: 120_000,
    },
  ],
});
