"""Synthetic handles only. No inference runtime."""
import unittest
from runner_queue import Queue


class Scheduling(unittest.TestCase):
    def setUp(self):
        self.q = Queue()

    def test_group_then_yield(self):
        q = self.q
        a, b, c = q.add("A", 3), q.add("B", 1), q.add("A", 1)
        self.assertEqual(q.status(b), "queued")
        for job in [a, c, b, a, a]:
            ticket = q.take()
            self.assertEqual(ticket.job, job)
            self.assertIsNone(q.take())
            self.assertEqual(q.status(job), "loading")
            q.ready(ticket)
            self.assertEqual(q.status(job), "analyzing")
            self.assertTrue(q.finish(ticket))
        self.assertIsNone(q.take())
        self.assertEqual(q.status(a), "done")

    def test_cancel_does_not_free_slot_early(self):
        q = self.q
        a, b = q.add("A", 2), q.add("B", 1)
        old = q.take()
        q.cancel(a)
        self.assertIsNone(q.take())
        self.assertFalse(q.ready(old))
        self.assertFalse(q.finish(old))
        self.assertEqual(q.status(a), "cancelled")
        current = q.take()
        self.assertFalse(q.finish(old))
        self.assertEqual(q.status(b), "loading")
        q.ready(current)
        q.cancel(b)
        self.assertFalse(q.finish(current))

    def test_bounds_and_recovery(self):
        q = self.q
        for count in [0, 9, -1, True]:
            with self.assertRaises(ValueError):
                q.add("A", count)
        jobs = [q.add("A", 1) for _ in range(8)]
        with self.assertRaises(ValueError):
            q.add("A", 1)
        q.cancel(jobs[1])
        t = q.take()
        self.assertFalse(q.finish(t, failed=True))
        self.assertEqual(q.status(jobs[0]), "failed")
        self.assertEqual(q.take().job, jobs[2])

    def test_no_success_without_ready(self):
        q = self.q
        job = q.add("A", 1)
        self.assertFalse(q.finish(q.take()))
        self.assertEqual(q.status(job), "failed")
