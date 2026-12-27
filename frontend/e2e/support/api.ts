import { randomInt, randomUUID } from 'node:crypto'
import { expect, type APIRequestContext, type APIResponse } from '@playwright/test'

/**
 * For the accounts of a throwaway database, which the tests create themselves. It protects nothing,
 * and no other database has these accounts.
 */
export const PASSWORD = 'Tajriba-e2e-2026'
export const ADMIN = { username: 'e2e-admin', fullName: 'صاحب محل للتجربة' }

export type Customer = { id: number; fullName: string; phone: string }
export type Product = { id: number; name: string; price: string }
export type Invoice = { id: number; invoiceNo: number; totalAmount: string }
export type Receipt = { id: number; receiptNo: number; customerBalance: string }
export type Role = { role: 'ADMIN' | 'VIEWER' | 'CUSTOM'; permissions?: string[] }

/** Invented, and new on every run, so that the tests also pass on a database that they used before. */
export function newCustomerDetails(name = 'زبون تجربة') {
  const number = String(randomInt(10_000_000)).padStart(7, '0')
  return { fullName: `${name} ${number}`, phone: `079${number}` }
}
/** The number has always nine digits, so no name is a part of another. */
export const newProductName = (name: string) =>
  `${name} تجربة ${randomInt(100_000_000, 1_000_000_000)}`

export const cash = (amount: string) => ({ amount, method: 'CASH' })

/** Talks to the server as the page does, with the session of its context. */
export class Api {
  readonly request: APIRequestContext

  constructor(request: APIRequestContext) {
    this.request = request
  }

  async get<T>(path: string): Promise<T> {
    const answer = await this.request.get(path)
    expect(answer.status(), `GET ${path}: ${await answer.text()}`).toBe(200)
    return (await answer.json()) as T
  }

  /** Whatever the answer is. A test of a refusal looks at it. */
  async send(path: string, data: unknown, method = 'POST'): Promise<APIResponse> {
    const csrf = await this.get<{ headerName: string; token: string }>('/api/auth/csrf')
    return this.request.fetch(path, { method, data, headers: { [csrf.headerName]: csrf.token } })
  }

  async change<T = void>(path: string, data: unknown, method?: string): Promise<T> {
    const answer = await this.send(path, data, method)
    const text = await answer.text()
    expect(answer.ok(), `${path}: ${text}`).toBe(true)
    return (text ? JSON.parse(text) : undefined) as T
  }

  signIn = (username: string, password = PASSWORD) =>
    this.change('/api/auth/login', { username, password })

  // ---- what a test starts from

  async addCustomer(name?: string): Promise<Customer> {
    const details = newCustomerDetails(name)
    // The number may have been invented before
    const body = { ...details, confirmed: ['DUPLICATE_PHONE'] }
    return { ...details, ...(await this.change<{ id: number }>('/api/customers', body)) }
  }

  /** The categories come with the system. */
  async ordinaryCategory() {
    type Category = { id: number; name: string; card: boolean }
    const category = (await this.get<Category[]>('/api/categories')).find(({ card }) => !card)
    if (!category) throw new Error('every category is for cards')
    return category
  }

  async addProduct(name: string, price: string, brand?: string): Promise<Product> {
    const product = {
      name: newProductName(name),
      categoryId: (await this.ordinaryCategory()).id,
      defaultPrice: price,
      brand,
    }
    const { id } = await this.change<{ id: number }>('/api/products', product)
    return { id, name: product.name, price }
  }

  async setPrice({ id, name }: Product, defaultPrice: string) {
    const { id: categoryId } = await this.ordinaryCategory()
    const list = await this.get<{ items: { id: number; updatedAt: string }[] }>(
      `/api/products?q=${encodeURIComponent(name)}`,
    )
    // As the form does: the moment of the values that were read
    const { updatedAt } = list.items.find((product) => product.id === id)!
    await this.change(`/api/products/${id}`, { name, categoryId, defaultPrice, updatedAt }, 'PUT')
  }

  /** One piece, today or on an earlier day, with nothing paid. */
  sell(customer: Customer, product: Product, invoiceDate: string | null = null) {
    return this.change<Invoice>('/api/invoices', saleOf(customer, product, invoiceDate))
  }

  /** From the oldest invoice, after the same preview that the page shows. */
  async pay(customer: Customer, amount: string): Promise<Receipt> {
    return this.change<Receipt>('/api/payments', await this.reviewedPayment(customer, amount))
  }

  /** What the page sends when the user confirms the review. */
  async reviewedPayment(customer: Customer, amount: string) {
    const payment = paymentOf(customer, amount)
    type Preview = {
      paidAt: string
      balanceBefore: string
      allocations: { invoiceId: number; amount: string }[]
    }
    const seen = await this.change<Preview>('/api/payments/preview', payment)
    return {
      ...payment,
      reviewed: {
        paidAt: seen.paidAt,
        balance: seen.balanceBefore,
        allocations: seen.allocations.map(({ invoiceId, amount }) => ({ invoiceId, amount })),
      },
    }
  }

  balanceOf = async ({ id }: Customer) =>
    (await this.get<{ remaining: string }>(`/api/customers/${id}`)).remaining

  // ---- users

  /** With a temporary password, as an ADMIN gives it. */
  async addUser({ role, permissions = [] }: Role) {
    const username = `e2e-${randomInt(1_000_000_000)}`
    const fullName = `موظف تجربة ${username.slice(4)}`
    await this.change('/api/users', {
      username,
      fullName,
      password: TEMPORARY_PASSWORD,
      role,
      permissions,
    })
    return { username, fullName }
  }

  /** The system takes seven active users, so none of a test may stay. */
  async stopUsers(isOurs: (username: string) => boolean) {
    type User = { id: number; username: string; active: boolean }
    for (const { id, username, active } of await this.get<User[]>('/api/users'))
      if (active && isOurs(username))
        await this.change(`/api/users/${id}/status`, { active: false })
  }
}

export const TEMPORARY_PASSWORD = 'Muaqqata-e2e-2026'

/** @param invoiceDate null for today */
export const saleOf = (
  customer: Customer,
  { id, price }: Product,
  invoiceDate: string | null = null,
) => ({
  requestKey: randomUUID(),
  customerId: customer.id,
  invoiceDate,
  items: [{ productId: id, quantity: 1, unitPrice: price, listPrice: price }],
})

export const paymentOf = (customer: Customer, amount: string) => ({
  requestKey: randomUUID(),
  customerId: customer.id,
  ...cash(amount),
})

const DAY = 24 * 60 * 60 * 1000

/** A day before today in the shop, as YYYY-MM-DD. */
export const daysAgo = (days: number) =>
  new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Amman' }).format(Date.now() - days * DAY)
