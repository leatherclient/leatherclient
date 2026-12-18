// Shared PR description validation for the CI checklist and the PR checklist bot.

const stripComments = s => s.replace(/<!--[\s\S]*?-->/g, '').trim();

function sectionText(body, heading) {
  const re = new RegExp(`^##\\s+${heading}\\s*$`, 'im');
  const start = body.search(re);
  if (start === -1) return '';
  const lineEnd = body.indexOf('\n', start);
  const rest = lineEnd === -1 ? '' : body.slice(lineEnd + 1);
  const next = rest.search(/^##\s+/m);
  return stripComments(next === -1 ? rest : rest.slice(0, next));
}

const stripPlaceholders = s => s
  .split('\n')
  .map(l => l.replace(/<[^>]*>/g, '').trim())
  .filter(Boolean)
  .join('\n')
  .trim();

function checkPullRequest(body) {
  body = (body || '').replace(/\r\n/g, '\n');
  const missing = [];

  const what = stripPlaceholders(sectionText(body, 'What does this PR do\\?'));
  if (what.length < 10) missing.push('Fill out **What does this PR do?** (replace the placeholder with a short description).');

  const tested = stripPlaceholders(sectionText(body, 'How was it tested\\?'));
  if (tested.length < 5) missing.push('Fill out **How was it tested?** (replace the placeholder with OS, version, and steps).');

  const noAi = /-\s*\[[xX]\]\s*No AI tools were used for this PR\./.test(body);
  const yesAi = /-\s*\[[xX]\]\s*AI tools were used/.test(body);
  if (!noAi && !yesAi) {
    missing.push('Check one box under **AI Usage Disclosure (Required)**.');
  } else if (noAi && yesAi) {
    missing.push('Check only **one** box under **AI Usage Disclosure (Required)** (not both).');
  } else if (yesAi) {
    const aiSection = stripPlaceholders(sectionText(body, 'AI Usage Disclosure \\(Required\\)')
      .split('\n')
      .filter(l => !/^\s*-\s*\[[ xX]\]/.test(l))
      .join('\n'));
    if (aiSection.length < 5) {
      missing.push('Describe which frontier model/tool you used and what files/functions it touched under **AI Usage Disclosure**.');
    }
  }

  const requiredChecks = [
    ['I read, understand, and tested my changes locally.', /-\s*\[[xX]\]\s*I read, understand, and tested my changes locally\./],
    ['All Protected Mechanisms remain intact.', /-\s*\[[xX]\]\s*All Protected Mechanisms/],
    ['Contribution submitted under Section 7 of LICENSE.txt.', /-\s*\[[xX]\]\s*I agree that my contribution is submitted under Section 7/],
  ];
  for (const [label, re] of requiredChecks) {
    if (!re.test(body)) missing.push(`Check: **${label}**`);
  }

  return missing;
}

function explain(missing) {
  if (missing.length === 0) {
    return 'All PR form fields, AI disclosure, and checklist items are complete. Ready for review!';
  }
  return [
    "Thanks for opening a PR! The required PR checklist isn't complete yet.",
    '',
    '**How to fix it:**',
    '1. Click **Edit** on your PR description.',
    '2. Replace every `< ... >` placeholder with real text.',
    '3. Tick each required box by changing `[ ]` to `[x]`.',
    '4. Save the description — the checks will rerun automatically and this comment will update.',
    '',
    '**Still needed:**',
    ...missing.map(m => `- [ ] ${m}`),
    '',
    'Copy the sections from [`.github/pull_request_template.md`](.github/pull_request_template.md) if you need an example.',
  ].join('\n');
}

module.exports = { checkPullRequest, explain };
