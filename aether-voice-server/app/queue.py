"""Background job worker for queued TTS jobs with honest states.

States: queued -> running -> succeeded / failed / cancelled / timed_out.
Jobs are persisted in SQLite, so queued work and results survive a restart.
"""
from __future__ import annotations

import asyncio
import time

from .audio import wrap_wav
from .engines import EngineManager, SynthesisError
from .store import Store


class JobWorker:
    def __init__(self, store: Store, engines: EngineManager, queue: asyncio.Queue[str], job_timeout_s: float):
        self.store = store
        self.engines = engines
        self.queue = queue
        self.job_timeout_s = job_timeout_s
        self._task: asyncio.Task | None = None
        self._current_job: str | None = None
        self._stop = False

    def start(self) -> None:
        self._task = asyncio.create_task(self._run(), name="aether-voice-job-worker")

    async def stop(self) -> None:
        self._stop = True
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            if self._current_job:
                self.store.update_job(
                    self._current_job, status="failed", error="interrupted by shutdown", finished_at=time.time()
                )
                self._current_job = None

    async def _run(self) -> None:
        while not self._stop:
            job_id = await self.queue.get()
            try:
                await self._process(job_id)
            except asyncio.CancelledError:
                raise
            except Exception as exc:  # never kill the worker loop
                self.store.update_job(
                    job_id, status="failed", error=f"worker error: {type(exc).__name__}: {exc}",
                    finished_at=time.time(),
                )
                self.store.audit("system", "job.failed", f"#{job_id} worker error", ok=False)
            finally:
                self.queue.task_done()

    async def _process(self, job_id: str) -> None:
        job = self.store.get_job(job_id)
        if not job or job["status"] != "queued":
            return
        self._current_job = job_id
        self.store.update_job(job_id, status="running", started_at=time.time())
        self.store.audit("system", "job.running", f"#{job_id} kind={job['kind']}", ok=True)
        try:
            res = await asyncio.wait_for(
                self.engines.synthesize(
                    text=job["text"],
                    language=job["language"],
                    voice=job["voice"],
                    preferred_engine=job["engine"],
                    speed=job["speed"],
                    timeout_s=max(self.job_timeout_s, 1.0) + 5.0,
                ),
                timeout=self.job_timeout_s,
            )
        except asyncio.TimeoutError:
            self._current_job = None
            self.store.update_job(
                job_id, status="timed_out", error=f"job exceeded {self.job_timeout_s:g}s", finished_at=time.time()
            )
            self.store.audit("system", "job.timed_out", f"#{job_id}", ok=False)
            return
        except SynthesisError as exc:
            self._current_job = None
            self.store.update_job(job_id, status="failed", error=str(exc), finished_at=time.time())
            self.store.audit("system", "job.failed", f"#{job_id} {exc.code}", ok=False)
            return
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            self._current_job = None
            self.store.update_job(
                job_id, status="failed", error=f"{type(exc).__name__}: {exc}", finished_at=time.time()
            )
            self.store.audit("system", "job.failed", f"#{job_id} exception", ok=False)
            return

        latest = self.store.get_job(job_id) or {}
        if latest.get("cancel_requested"):
            self._current_job = None
            self.store.update_job(job_id, status="cancelled", error="cancelled by owner", finished_at=time.time())
            self.store.audit("system", "job.cancelled", f"#{job_id}", ok=True)
            return

        fname = f"{job_id}.wav"
        wav = wrap_wav(res.sample_rate, res.pcm)
        (self.store.jobs_dir / fname).write_bytes(wav)
        self._current_job = None
        self.store.update_job(
            job_id,
            status="succeeded",
            result_file=fname,
            result_engine=res.engine_id,
            result_voice=res.voice,
            sample_rate=res.sample_rate,
            finished_at=time.time(),
        )
        self.store.audit("system", "job.succeeded", f"#{job_id} engine={res.engine_id} bytes={len(wav)}", ok=True)
