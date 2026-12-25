namespace AirMouse.Core;

/// <summary>Sliding 64-packet anti-replay window for low-latency UDP packets.</summary>
public sealed class ReplayWindow
{
    private readonly object _lock = new();
    private ulong _highest;
    private ulong _bitmap;
    private bool _initialized;

    public bool TryAccept(ulong sequence)
    {
        if (sequence == 0) return false;

        lock (_lock)
        {
            if (!_initialized)
            {
                _initialized = true;
                _highest = sequence;
                _bitmap = 1UL;
                return true;
            }

            if (sequence > _highest)
            {
                var diff = sequence - _highest;
                _bitmap = diff >= 64 ? 1UL : (_bitmap << (int)diff) | 1UL;
                _highest = sequence;
                return true;
            }

            var delta = _highest - sequence;
            if (delta >= 64) return false;

            var mask = 1UL << (int)delta;
            if ((_bitmap & mask) != 0) return false;

            _bitmap |= mask;
            return true;
        }
    }
}
