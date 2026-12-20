from math import sqrt

import torch
from torch import nn


class SequenceModel(nn.Module):
    """Checkpoint-compatible Phase 3 LSTM and single-head LSTM attention."""

    def __init__(self, *, attention: bool, units: int, layers: int, dropout: float):
        super().__init__()
        self.attention = attention
        self.encoder = nn.LSTM(
            input_size=6, hidden_size=units, num_layers=layers,
            batch_first=True, dropout=dropout if layers > 1 else 0.0,
        )
        self.dropout = nn.Dropout(dropout)
        if attention:
            self.context_scale = nn.Parameter(torch.ones(1))
        self.readout = nn.Linear(units * (2 if attention else 1), 1)

    def forward(self, x):
        states, _ = self.encoder(x)
        last = states[:, -1, :]
        if self.attention:
            scores = (states * last[:, None, :]).sum(dim=-1) / sqrt(last.shape[-1])
            weights = torch.softmax(scores * self.context_scale, dim=1)
            last = torch.cat([last, (states * weights[:, :, None]).sum(dim=1)], dim=1)
        return self.readout(self.dropout(last)).squeeze(-1)
