import { expect, test, type Browser, type BrowserContext, type Page } from '@playwright/test';

/**
 * Contexts made with browser.newContext() are not closed by Playwright between tests: their videos would keep
 * streaming and slow down later tests (the 10s clip then stalls before it ends). Close them after each test.
 */
const openContexts: BrowserContext[] = [];
test.afterEach(async () => {
  await Promise.all(openContexts.splice(0).map((c) => c.close()));
});

/** Each user gets an isolated browser context = a separate device. `pod` picks the WebSocket pod. */
async function loginAs(browser: Browser, user: 'alice' | 'bob' | 'carol', pod?: number): Promise<Page> {
  const context = await browser.newContext();
  openContexts.push(context);
  const page = await context.newPage();
  await page.goto(`/login${pod ? `?pod=${pod}` : ''}`);
  await page.getByTestId(`login-${user}`).click();
  await expect(page.getByTestId('whoami')).toBeVisible();
  return page;
}

async function createParty(alice: Page, videoLabel: RegExp): Promise<string> {
  await alice.getByTestId('video').selectOption({ label: (await alice.getByTestId('video').locator('option')
    .filter({ hasText: videoLabel }).first().textContent())! });
  // At least one invitee besides the host is required: the button starts disabled.
  await expect(alice.getByTestId('create')).toBeDisabled();
  await alice.getByTestId('invitee').fill('9000000001'); // the host's own number does not count
  await expect(alice.getByTestId('create')).toBeDisabled();
  await alice.getByTestId('invitee').fill('9000000002');
  await alice.getByTestId('invitee').press('Enter');
  await alice.getByTestId('create').click();
  const url = await alice.getByTestId('share-url').inputValue();
  return new URL(url).pathname;
}

async function join(page: Page, path: string) {
  await page.goto(path);
  await page.getByTestId('join').click();
  await expect(page.getByTestId('room')).toBeVisible();
}

const player = (p: Page) => p.getByTestId('player');

test('host on pod A, viewer on pod B: sync, chat, access control, host disconnect', async ({ browser }) => {
  const alice = await loginAs(browser, 'alice');
  const path = await createParty(alice, /Big Buck Bunny ·/);

  // Not invited -> 403 screen, before any socket is opened.
  const carol = await loginAs(browser, 'carol');
  await carol.goto(path);
  await expect(carol.getByTestId('error-screen')).toHaveAttribute('data-code', 'NOT_INVITED');

  // Unknown link -> 404 screen.
  await carol.goto('/w/doesNotExist');
  await expect(carol.getByTestId('error-screen')).toHaveAttribute('data-code', 'LINK_NOT_FOUND');

  const bob = await loginAs(browser, 'bob', 8083);
  await join(bob, path);
  await expect(bob.getByTestId('lobby')).toBeVisible();
  await expect(bob.getByTestId('start')).toHaveCount(0); // only the host can start

  await join(alice, path);
  // count, not name: logging in with a name renames the seeded user
  await expect(alice.getByTestId('participants')).toContainText('Watching now · 2');
  await alice.getByTestId('start').click();

  // Viewer UI has no playback controls; host UI does.
  await expect(player(bob)).toHaveAttribute('data-playback', 'PLAYING');
  await expect(bob.getByTestId('viewer-controls')).toBeVisible();
  await expect(bob.getByTestId('play-pause')).toHaveCount(0);
  await expect(bob.getByTestId('seek')).toHaveCount(0);

  // Host pauses on pod A -> viewer on pod B pauses (via Kafka).
  await alice.getByTestId('play-pause').click();
  await expect(player(bob)).toHaveAttribute('data-playback', 'PAUSED');
  await alice.getByTestId('play-pause').click();
  await expect(player(bob)).toHaveAttribute('data-playback', 'PLAYING');

  // A viewer forging a control command is rejected by the server.
  await bob.evaluate(() => (window as unknown as { __wp: { control(a: string): void } }).__wp.control('PAUSE'));
  await expect(bob.getByRole('alert')).toContainText('Only the host');
  await expect(player(alice)).toHaveAttribute('data-playback', 'PLAYING');

  // Chat + reactions cross pods.
  await bob.getByLabel('Chat message').fill('hello from pod B');
  await bob.getByLabel('Chat message').press('Enter');
  await expect(alice.getByTestId('chat')).toContainText('hello from pod B');

  // Host leaves -> viewer paused with countdown -> party ends when grace runs out.
  await alice.context().close();
  await expect(bob.getByTestId('host-away')).toBeVisible({ timeout: 15_000 });
  await expect(player(bob)).toHaveAttribute('data-playback', 'PAUSED');
  await expect(bob.getByTestId('ended-screen')).toHaveAttribute('data-reason', 'HOST_TIMEOUT', { timeout: 75_000 });
});

test('host can use only one device; a second device is refused', async ({ browser }) => {
  const alice = await loginAs(browser, 'alice');
  const path = await createParty(alice, /Sintel/);
  await join(alice, path);

  const aliceLaptop = await loginAs(browser, 'alice', 8083);
  await aliceLaptop.goto(path);
  await aliceLaptop.getByTestId('join').click();
  await expect(aliceLaptop.getByTestId('error-screen')).toHaveAttribute('data-code', 'HOST_ACTIVE_ELSEWHERE');
  await expect(alice.getByTestId('room')).toBeVisible();
});

test('late joiner lands at the current position; non-host on two devices counts once', async ({ browser }) => {
  const alice = await loginAs(browser, 'alice');
  const path = await createParty(alice, /Elephants Dream/);
  await join(alice, path);
  await alice.getByTestId('start').click();
  await expect(player(alice)).toHaveAttribute('data-playback', 'PLAYING');
  await alice.waitForTimeout(6000);

  const bobPhone = await loginAs(browser, 'bob', 8083);
  await join(bobPhone, path);
  const bobLaptop = await loginAs(browser, 'bob');
  await join(bobLaptop, path);
  await expect(alice.getByTestId('participants')).toContainText('2 devices');

  // The late joiner's expected position is computed from time_elapsed + time since state_updated_at.
  const position = await bobPhone.evaluate(async () => {
    const v = document.querySelector('video')!;
    await new Promise((r) => setTimeout(r, 3000));
    return v.currentTime;
  });
  const hostPosition = await alice.evaluate(() => document.querySelector('video')!.currentTime);
  expect(position).toBeGreaterThan(5);
  expect(Math.abs(position - hostPosition)).toBeLessThan(2.5);
});

test('VOD finishing ends the party for everyone', async ({ browser }) => {
  const alice = await loginAs(browser, 'alice');
  const path = await createParty(alice, /10 second clip/);
  const bob = await loginAs(browser, 'bob', 8083);
  await join(bob, path);
  await join(alice, path);
  await alice.getByTestId('start').click();
  await expect(bob.getByTestId('ended-screen')).toHaveAttribute('data-reason', 'VIDEO_FINISHED', { timeout: 30_000 });
});

test('live: no seeking, everyone at the live edge, host can still pause/resume', async ({ browser }) => {
  const alice = await loginAs(browser, 'alice');
  const path = await createParty(alice, /Live Channel/);
  await join(alice, path);
  await alice.getByTestId('start').click();
  await expect(player(alice)).toHaveAttribute('data-playback', 'PLAYING');
  await expect(alice.getByTestId('seek')).toHaveCount(0);
  await expect(alice.getByTestId('host-controls')).toContainText('seeking is disabled');

  const bob = await loginAs(browser, 'bob', 8083);
  await join(bob, path);
  const liveEdgeSec = () => ((Date.now() - 1767225600000) % (734 * 1000)) / 1000;
  await expect.poll(async () => {
    const t = await bob.evaluate(() => document.querySelector('video')!.currentTime);
    return Math.abs(t - liveEdgeSec());
  }, { timeout: 20_000 }).toBeLessThan(2);

  await alice.getByTestId('play-pause').click();
  await expect(player(bob)).toHaveAttribute('data-playback', 'PAUSED');
  await bob.waitForTimeout(4000);
  await alice.getByTestId('play-pause').click();
  await expect(player(bob)).toHaveAttribute('data-playback', 'PLAYING');
  // After resuming, viewers jump back to the live edge rather than continuing from where they paused.
  await expect.poll(async () => {
    const t = await bob.evaluate(() => document.querySelector('video')!.currentTime);
    return Math.abs(t - liveEdgeSec());
  }, { timeout: 20_000 }).toBeLessThan(2);
});
