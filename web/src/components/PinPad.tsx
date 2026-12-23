interface PinPadProps {
  value: string;
  onChange: (next: string) => void;
  disabled?: boolean;
  label?: string;
}

const KEYS = ["1", "2", "3", "4", "5", "6", "7", "8", "9", "CLR", "0", "DEL"];

export function PinPad({ value, onChange, disabled = false, label = "4-Digit PIN" }: PinPadProps) {
  function handleKey(key: string) {
    if (disabled) return;
    if (key === "CLR") {
      onChange("");
      return;
    }
    if (key === "DEL") {
      onChange(value.slice(0, -1));
      return;
    }
    if (value.length < 4) {
      onChange(`${value}${key}`);
    }
  }

  return (
    <div className="pin-block">
      <span className="field-label">{label}</span>
      <div className="pin-dots" aria-live="polite" aria-label={`${value.length} of 4 digits entered`}>
        {[0, 1, 2, 3].map((idx) => (
          <span
            key={idx}
            className={`pin-dot ${idx < value.length ? "pin-dot--filled" : ""}`}
            aria-hidden="true"
          />
        ))}
      </div>
      <div className="pin-grid" role="group" aria-label="PIN keypad">
        {KEYS.map((key) => (
          <button
            key={key}
            type="button"
            className={`pin-key ${key === "CLR" || key === "DEL" ? "pin-key--action" : ""}`}
            onClick={() => handleKey(key)}
            disabled={disabled}
            aria-label={key === "CLR" ? "Clear PIN" : key === "DEL" ? "Delete last digit" : key}
          >
            {key}
          </button>
        ))}
      </div>
    </div>
  );
}
