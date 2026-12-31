"""Single-owner scheduling contract for one isolated worker. No payloads or model API."""
from collections import OrderedDict
from dataclasses import dataclass


@dataclass(frozen=True)
class Ticket:
    job: int
    model: str
    index: int


class Queue:
    """Call only on one event loop. A worker must acknowledge stop before finish."""
    def __init__(self):
        self.pending = {}
        self.history = OrderedDict()
        self.active = None
        self.phase = self.last = None
        self.streak = self.serial = 0

    def add(self, model, count):
        if not isinstance(model, str) or not 1 <= len(model.strip()) <= 128:
            raise ValueError("Expected a bounded model handle")
        if type(count) is not int or not 1 <= count <= 8 or len(self.pending) >= 8:
            raise ValueError("Queue or chunk limit")
        self.serial += 1
        self.pending[self.serial] = (model, 0, count)
        return self.serial

    def status(self, job):
        if self.active and self.active.job == job:
            return self.phase
        return "queued" if job in self.pending else self.history.get(job)

    def take(self):
        if self.active or not self.pending:
            return None
        # Prefer a second item from the same model, then honor oldest other work.
        same = [j for j, row in self.pending.items() if row[0] == self.last]
        other = [j for j in self.pending if j not in same]
        job = (same if same and self.streak < 2 else other or same)[0]
        model, index, _ = self.pending[job]
        self.streak = self.streak + 1 if model == self.last else 1
        self.last = model
        self.active = Ticket(job, model, index)
        self.phase = "loading"
        return self.active

    def ready(self, ticket):
        if ticket is not self.active or self.phase != "loading":
            return False
        self.phase = "analyzing"
        return True

    def _retire(self, job, state):
        del self.pending[job]
        self.history[job] = state
        if len(self.history) > 32:
            self.history.popitem(last=False)

    def cancel(self, job):
        if self.active and self.active.job == job:
            self.phase = "cancelling"
        elif job in self.pending:
            self._retire(job, "cancelled")

    def finish(self, ticket, failed=False):
        if ticket is None or ticket is not self.active:
            return False
        phase = self.phase
        self.active = self.phase = None
        job = ticket.job
        if failed or phase != "analyzing":
            self._retire(job, "cancelled" if phase == "cancelling" else "failed")
            return False
        model, index, count = self.pending.pop(job)
        self.pending[job] = (model, index + 1, count)
        if index + 1 == count:
            self._retire(job, "done")
        return True
