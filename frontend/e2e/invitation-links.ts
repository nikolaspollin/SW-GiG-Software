import { readFile } from 'node:fs/promises';

// The test backend has no email service, so it writes invitation links to its log.
// The path matches logging.file.name in playwright.config.ts.
const BACKEND_LOG = '../backend/target/e2e.log';

/** Returns the link of the invitation that was issued last. */
export async function latestInvitationLink() {
    const log = await readFile(BACKEND_LOG, 'utf-8');
    const link = log.match(/http\S+#token=\S+/g)?.at(-1);
    if (!link) throw new Error('No invitation link in the backend log');
    return link;
}
