package com.example.queuectl;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class WorkerManager {
    private final QueueManager queueManager;
    private final List<Thread> workers = new ArrayList<>();
    private final List<Worker> workerRunnables = new ArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    public WorkerManager(QueueManager queueManager) {
        this.queueManager = queueManager;
    }

    public synchronized void startWorkers(int count) {
        if (running.get()) return;
        running.set(true);
        for (int i = 0; i < count; i++) {
            Worker w = new Worker(queueManager);
            Thread t = new Thread(w, "worker-" + i);
            workers.add(t);
            workerRunnables.add(w);
            t.start();
        }
    }

    public synchronized void stopWorkers() {
        if (!running.get()) return;
        running.set(false);
        for (Worker w : workerRunnables) {
            w.stop();
        }
        for (Thread t : workers) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        workers.clear();
        workerRunnables.clear();
    }

    public synchronized int activeWorkerCount() {
        return workers.size();
    }
}
