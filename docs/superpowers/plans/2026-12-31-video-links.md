# Web capture recovery

- Reproduce a page where ordinary video links fall beyond 24 images and an embedded playlist is offered as a file. Add host fixtures for links, fragments, redirects and protected or local targets.
- Keep the 24-result review budget, reserve up to six places for late video candidates, label the media kind and identify unsupported stream cases. Keep source URLs private until review. Do not request any candidate automatically.
- Let the reviewer return to the original choices after a redirect without refetching the page. Test the actual Android dialog and the explicit retry path with synthetic data.
- Retain the exact Capture 0.10.6 source independently of the APK. Compare intent encoding against 0.10.21 and 0.10.22. Run both browser fixtures, host suites, independent review and full Test Lab.
