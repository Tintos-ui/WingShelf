"""Report every lint category and its change from the reviewed snapshot."""
from collections import Counter
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


def counts(xml):
    root = ET.fromstring(xml)
    if root.tag != 'issues':
        raise ValueError('Expected Android lint XML')
    return Counter(i.attrib['severity'] + '/' + i.attrib['id'] for i in root.findall('issue'))


if __name__ == '__main__':
    current = counts(Path(sys.argv[1]).read_bytes())
    baseline = json.loads(Path(__file__).with_name('lint-counts.json').read_text())
    print('### Android lint (advisory)\n')
    print('| Severity / rule | Current | Change |\n|---|---:|---:|')
    for rule in sorted(current.keys() | baseline.keys()):
        print(f'| {rule} | {current[rule]} | {current[rule]-baseline.get(rule, 0):+d} |')
    print(f'\nTotal: {sum(current.values())}. Review the full report even when counts match.')
    if current['Error/LintError'] or current['Fatal/LintError']:
        raise SystemExit('Lint reported an internal failure')
