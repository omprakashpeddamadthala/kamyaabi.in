import axiosInstance from './axiosInstance';
import type { ApiResponse } from '../types';

export interface PincodeServiceability {
  serviceable: boolean;
  pincode: string;
  city?: string;
  state?: string;
  estimatedDays?: number;
  courierName?: string;
  codAvailable?: string;
  message?: string;
}

export const shippingApi = {
  getCachedEstimate: () =>
    axiosInstance.get<ApiResponse<PincodeServiceability>>('/api/delivery/cached-estimate'),
};
