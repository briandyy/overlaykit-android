# GitHub Actions pause

On 12 December 2026 (Asia/Kuala_Lumpur), the repository paused GitHub Actions
because an account billing lock prevented runner allocation. The workflow
files were moved here byte for byte.

After GitHub clears the lock, move every archived workflow back into
`.github/workflows/`. Keep this README out of the workflow directory. Place the
restored workflows on the default branch through the usual review process.
Enable each manually disabled workflow in the GitHub Actions tab, then run each
once with its `workflow_dispatch` entry and check the result before relying on
GitHub Actions again. For the release workflow, use an approved release version
because the run creates a tag and publishes a release.
