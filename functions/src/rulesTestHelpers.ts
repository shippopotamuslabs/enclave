import { expect } from 'chai';
import {
    initializeTestEnvironment,
    RulesTestEnvironment,
} from '@firebase/rules-unit-testing';
import * as fs from 'fs';
import * as path from 'path';

// Shared rules-environment boilerplate (ENC-954): resolves the
// firestore.rules path pinned in firebase.json so every rules suite tests
// exactly the rules file that ships, never a divergent copy.
export async function initializeFirestoreRulesEnvironment(
    projectId: string,
): Promise<RulesTestEnvironment> {
    const repoRoot = path.resolve(__dirname, '..', '..');
    const firebaseJson = JSON.parse(fs.readFileSync(path.join(repoRoot, 'firebase.json'), 'utf8')) as {
        firestore?: { rules?: string };
    };
    const rulesPath = firebaseJson.firestore?.rules;
    expect(rulesPath).to.equal('firestore.rules');
    return initializeTestEnvironment({
        projectId,
        firestore: {
            rules: fs.readFileSync(path.join(repoRoot, rulesPath!), 'utf8'),
        },
    });
}
