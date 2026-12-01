# Queue

- Marked means queued: there is one list, stored as `queue_item` (`04-library-cache.md`).
- Download order is the order files were marked. A folder mark appends its files in tree order. Unmarking removes them from the queue.
- Queue screen: a numbered list. Select an item, enter a position in a numeric dialog, and items below reflow.
- Out-of-range or invalid input warns and moves the item to the nearest legal position (1..N).
- Items can be removed from the queue. Downloading starts from the queue screen.
- Each profile has its own queue (`03-accounts-onboarding.md`).
- Queue items whose file has disappeared from TorBox are flagged and kept until removed (`04-library-cache.md`).
